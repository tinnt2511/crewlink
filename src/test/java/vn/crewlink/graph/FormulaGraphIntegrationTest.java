package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.payroll.PayrollComponentOrder;
import vn.crewlink.support.AbstractIntegrationTest;

/** Đồ thị công thức lương: chặn vòng lặp khi lưu, thứ tự tính khớp engine, phân tích tác động. */
@SuppressWarnings("unchecked")
class FormulaGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired PayrollComponentOrder engineOrder;
	private UUID tenant;
	private String token;
	private final LocalDate effective = LocalDate.of(2026, 1, 1);

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "FGR-" + tenant);
		for (String code : new String[] {"GRAPH_PAYROLL_QUERY", "PAYROLL_CONFIGURE", "PAYROLL_READ"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "payroll");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		token = login(true);
	}
	private String login(boolean withRole) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		if (withRole) jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }
	private String payroll() { return "/api/payroll/tenants/" + tenant; }
	private String graph() { return "/api/graph/tenants/" + tenant + "/payroll"; }

	private String component(String code, int sort, String formula) {
		var r = rest.postForEntity(payroll() + "/components", auth(token, Map.of("code", code, "name", "TP " + code, "kind", "EARNING", "sortOrder", sort,
				"formula", formula, "effectiveFrom", effective.toString())), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) r.getBody().get("id");
	}
	private org.springframework.http.ResponseEntity<Map> version(String id, String formula, LocalDate from) {
		return rest.postForEntity(payroll() + "/components/" + id + "/versions", auth(token, Map.of("formula", formula, "effectiveFrom", from.toString())), Map.class);
	}
	private Map<String, Object> get(String path) {
		var r = rest.exchange(path, HttpMethod.GET, auth(token, null), Map.class);
		assertThat(r.getStatusCode()).as("%s %s", path, r.getBody()).isEqualTo(HttpStatus.OK);
		return r.getBody();
	}
	private List<String> graphOrder(LocalDate date) {
		return ((List<Map<String, Object>>) get(graph() + "/order?date=" + date).get("order")).stream().map(s -> (String) s.get("code")).toList();
	}
	@Test void cycleIsRejectedOnSaveWithThePathAndTheGraphStaysAcyclic() {
		String a = component("tong_a", 1, "luong_cb");
		component("tong_b", 2, "tong_a * 2");
		component("tong_c", 3, "tong_b + 1");
		var cycle = version(a, "tong_c + 1", effective.plusMonths(6));       // tong_a → tong_c → tong_b → tong_a
		assertThat(cycle.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		List<String> path = List.of(((String) cycle.getBody().get("detail")).substring("Công thức tham chiếu vòng: ".length()).split(" → "));
		assertThat(path).hasSize(4).startsWith(path.getLast()).containsAll(List.of("tong_a", "tong_b", "tong_c"));   // đường đi khép kín qua cả ba thành phần
		assertThat(rest.exchange(graph() + "/cycles", HttpMethod.GET, auth(token, null), List.class).getBody()).isEmpty();
		var selfLoop = version(a, "tong_a + 1", effective.plusMonths(6));
		assertThat(selfLoop.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat((String) selfLoop.getBody().get("detail")).contains("tong_a → tong_a");
	}

	@Test void detectsCyclesAlreadyPresentInTheGraph() {
		component("tong_a", 1, "luong_cb");
		component("tong_b", 2, "tong_a");
		// API chặn lưu vòng lặp nên làm hỏng dữ liệu trực tiếp: tong_a tham chiếu tong_b để có vòng a → b → a.
		jdbc.update("UPDATE payroll_component_versions SET formula = 'tong_b' WHERE component_id = (SELECT id FROM payroll_components WHERE tenant_id = ? AND code = 'tong_a')", tenant);
		var cycles = (List<Map<String, Object>>) (List<?>) rest.exchange(graph() + "/cycles", HttpMethod.GET, auth(token, null), List.class).getBody();
		assertThat(cycles).hasSize(1);
		List<String> path = (List<String>) cycles.getFirst().get("path");
		assertThat(path).hasSize(3).startsWith(path.getLast()).containsExactlyInAnyOrder("tong_a", "tong_b", path.getFirst());
	}

	@Test void topologicalOrderMatchesThePayrollEngineOnTheStandardTemplate() {
		var seeded = rest.postForEntity(payroll() + "/components/standard-template", auth(token, Map.of("effectiveFrom", effective.toString())), List.class);
		assertThat(seeded.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		List<String> expected = engineOrder.evaluationOrder(tenant, effective);
		assertThat(expected).hasSize(8);
		assertThat(graphOrder(effective)).containsExactlyElementsOf(expected);     // khớp từng vị trí, không chỉ cùng tập
		assertThat(get(graph() + "/order?date=" + effective).get("unresolvedReferences")).isEqualTo(List.of());
	}

	@Test void orderFollowsTheVersionEffectiveAtTheRequestedDate() {
		// sortOrder đảo ngược so với phụ thuộc để thứ tự phải do phụ thuộc quyết định; phiên bản 2 đổi phụ thuộc.
		String late = component("tp_cuoi", 1, "luong_cb");
		String mid = component("tp_giua", 2, "tp_cuoi");
		component("tp_dau", 3, "tp_giua + gio_ot_thuong");
		LocalDate change = effective.plusMonths(6);
		assertThat(version(mid, "luong_cb", change).getStatusCode()).isEqualTo(HttpStatus.CREATED);   // v2 bỏ phụ thuộc vào tp_cuoi
		assertThat(version(late, "tp_giua + 1", change).getStatusCode()).isEqualTo(HttpStatus.CREATED);   // đảo chiều phụ thuộc từ ngày đổi: tp_cuoi dùng tp_giua
		for (LocalDate d : List.of(effective, effective.plusMonths(3), change, change.plusMonths(1))) {
			List<String> expected = engineOrder.evaluationOrder(tenant, d);
			assertThat(graphOrder(d)).as("ngày %s", d).containsExactlyElementsOf(expected);
		}
		assertThat(graphOrder(effective)).containsExactly("tp_cuoi", "tp_giua", "tp_dau");
		assertThat(graphOrder(change)).containsExactly("tp_giua", "tp_cuoi", "tp_dau");
	}

	@Test void impactListsTransitiveDependentsWithDepthAndEmployeeCount() {
		component("co_ban", 1, "luong_cb");
		component("ngay", 2, "co_ban / cong_chuan");
		component("ot", 3, "ngay * gio_ot_thuong");
		component("thue", 4, "ot + co_ban");
		component("doc_lap", 5, "phu_cap");
		for (int i = 0; i < 3; i++) jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", UUID.randomUUID(), tenant, "I" + i, effective);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'IX', 'NV nghỉ', ?, 'TERMINATED')", UUID.randomUUID(), tenant, effective);
		Map<String, Object> variable = get(graph() + "/impact?code=luong_cb");
		assertThat(variable).containsEntry("kind", "Variable").containsEntry("scope", "TENANT");
		assertThat(((Number) variable.get("employeesAffected")).longValue()).isEqualTo(3);          // chỉ nhân viên ACTIVE
		List<Map<String, Object>> impacted = (List<Map<String, Object>>) variable.get("components");
		assertThat(impacted.stream().map(c -> c.get("code") + ":" + c.get("depth")).toList()).containsExactly("co_ban:1", "ngay:2", "thue:2", "ot:3");
		Map<String, Object> component = get(graph() + "/impact?code=co_ban");
		assertThat(component).containsEntry("kind", "PayComponent");
		assertThat(((List<Map<String, Object>>) component.get("components")).stream().map(c -> (String) c.get("code")).toList()).containsExactly("ngay", "thue", "ot");
		assertThat(((List<?>) get(graph() + "/impact?code=thue").get("components"))).isEmpty();      // lá: không ai phụ thuộc
		assertThat(((List<Map<String, Object>>) get(graph() + "/impact?code=phu_cap").get("components")).stream().map(c -> (String) c.get("code")).toList()).containsExactly("doc_lap");
	}

	private UUID unit(String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", id, tenant, code);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, NULL, ?, ?)", UUID.randomUUID(), id, code, effective);
		return id;
	}
	private void staff(UUID unit, String code, String status) {
		UUID employee = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, ?)", employee, tenant, code, effective, status);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 9)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, effective);
	}
	private void assignPolicy(String name, String targetType, UUID target, LocalDate from, LocalDate to) {
		UUID policy = UUID.randomUUID();
		jdbc.update("INSERT INTO policies (id, tenant_id, type, name, value, created_at, updated_at) VALUES (?, ?, 'OVERTIME', ?, '{\"weekdayMultiplier\": 1.5}'::jsonb, now(), now())", policy, tenant, name);
		jdbc.update("INSERT INTO policy_assignments (id, tenant_id, policy_id, policy_type, target_type, target_id, effective_from, effective_to, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 'OVERTIME', ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, policy, targetType, target, from, to);
	}
	private List<String> impactCodes(Map<String, Object> impact) {
		return ((List<Map<String, Object>>) impact.get("components")).stream().map(c -> (String) c.get("code")).toList();
	}

	@Test void impactOfAPolicyVariableIsSplitByPolicyGroupAndFollowsTheDate() {
		component("co_ban", 1, "luong_cb");
		String ot = component("ot_a", 2, "luong_cb * he_so_ot_thuong");
		component("ot_b", 3, "ot_a + 1");
		assertThat(version(ot, "luong_cb", LocalDate.of(2026, 6, 1)).getStatusCode()).isEqualTo(HttpStatus.CREATED); // từ tháng 6 không còn dùng hệ số OT
		UUID teamUnit = unit("TEAM"), otherUnit = unit("OTHER");
		for (int i = 0; i < 3; i++) staff(teamUnit, "T" + i, "ACTIVE");
		staff(teamUnit, "TX", "TERMINATED");
		staff(otherUnit, "O1", "ACTIVE");
		assignPolicy("OT chung", "TENANT", tenant, effective, null);
		assignPolicy("OT tổ", "ORG_UNIT", teamUnit, effective, LocalDate.of(2026, 5, 1));

		LocalDate march = LocalDate.of(2026, 3, 1), may = LocalDate.of(2026, 5, 15), july = LocalDate.of(2026, 7, 1);
		Map<String, Object> inMarch = get(graph() + "/impact?code=he_so_ot_thuong&date=" + march);
		assertThat(inMarch).containsEntry("scope", "POLICY").containsEntry("policyType", "OVERTIME").containsEntry("date", march.toString());
		assertThat(impactCodes(inMarch)).containsExactly("ot_a", "ot_b");
		assertThat(((Number) inMarch.get("employeesAffected")).longValue()).isEqualTo(4);         // 3 ACTIVE ở tổ + 1 ở đơn vị khác; TERMINATED không tính
		List<Map<String, Object>> groups = (List<Map<String, Object>>) inMarch.get("groups");
		assertThat(groups.stream().map(g -> g.get("policyName") + ":" + g.get("level") + ":" + g.get("employees")).toList())
				.containsExactly("OT tổ:ORG_UNIT:3", "OT chung:TENANT:1");
		// Sau khi chính sách của tổ hết hạn, cả bốn nhân viên rơi về chính sách công ty — cùng tập thành phần vì công thức chưa đổi.
		Map<String, Object> inMay = get(graph() + "/impact?code=he_so_ot_thuong&date=" + may);
		assertThat(((List<Map<String, Object>>) inMay.get("groups")).stream().map(g -> g.get("level") + ":" + g.get("employees")).toList()).containsExactly("TENANT:4");
		assertThat(impactCodes(inMay)).isEqualTo(impactCodes(inMarch));
		// Tác động theo ngày khớp tập thành phần engine thực sự dùng ở kỳ đó.
		for (LocalDate d : List.of(march, may, july)) {
			List<String> engine = engineOrder.evaluationOrder(tenant, d);
			List<String> impacted = impactCodes(get(graph() + "/impact?code=he_so_ot_thuong&date=" + d));
			assertThat(engine).containsAll(impacted);
			assertThat(impacted).as("ngày %s", d).isEqualTo(engine.stream().filter(c -> c.startsWith("ot_") && !d.isAfter(LocalDate.of(2026, 5, 31))).sorted().toList());
		}
		Map<String, Object> inJuly = get(graph() + "/impact?code=he_so_ot_thuong&date=" + july);
		assertThat(inJuly).containsEntry("scope", "NONE");
		assertThat(((Number) inJuly.get("employeesAffected")).longValue()).isZero();
		assertThat((List<?>) inJuly.get("groups")).isEmpty();
		// Đích không phải biến chính sách vẫn là cả công ty; cycles nhận ngày.
		assertThat(get(graph() + "/impact?code=co_ban&date=" + march)).containsEntry("scope", "TENANT");
		assertThat(rest.exchange(graph() + "/cycles?date=" + july, HttpMethod.GET, auth(token, null), List.class).getBody()).isEmpty();
		assertThat(rest.exchange(graph() + "/impact?code=co_ban&date=khong-phai-ngay", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test void errorsAre401Then403Then404AndMissingConfigurationIs404() {
		assertThat(rest.exchange(graph() + "/cycles", HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(graph() + "/cycles", HttpMethod.GET, auth(login(false), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/impact?code=khong_co", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(graph() + "/order?date=" + effective, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);   // chưa có thành phần nào
		assertThat(rest.exchange(graph() + "/impact", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);                 // thiếu code
	}

	@Test void impactAndOrderStayUnderOneSecondOnADenseDiamondGraph() {
		// 300 thành phần, mỗi thành phần phụ thuộc 3 thành phần liền trước → số đường đi tăng theo hàm mũ nếu duyệt đường đi không giới hạn.
		component("g0", 0, "luong_cb");
		for (int i = 1; i < 300; i++) {
			StringBuilder formula = new StringBuilder("g" + (i - 1));
			if (i >= 2) formula.append(" + g").append(i - 2);
			if (i >= 3) formula.append(" + g").append(i - 3);
			component("g" + i, i, formula.toString());
		}
		for (int i = 0; i < 3; i++) { get(graph() + "/impact?code=luong_cb"); get(graph() + "/order?date=2026-06-01"); }
		long worst = 0;
		for (int i = 0; i < 10; i++) {
			long start = System.nanoTime();
			Map<String, Object> impact = get(graph() + "/impact?code=luong_cb");
			worst = Math.max(worst, (System.nanoTime() - start) / 1_000_000);
			assertThat((List<?>) impact.get("components")).hasSize(300);
			start = System.nanoTime();
			Map<String, Object> order = get(graph() + "/order?date=2026-06-01");
			worst = Math.max(worst, (System.nanoTime() - start) / 1_000_000);
			assertThat(((List<?>) order.get("order"))).hasSize(300);
		}
		assertThat(worst).as("phân tích tác động / thứ tự phải ≤ 1 giây (ms)").isLessThanOrEqualTo(1000);
		List<String> order = ((List<Map<String, Object>>) get(graph() + "/order?date=2026-06-01").get("order")).stream().map(s -> (String) s.get("code")).toList();
		assertThat(order.getFirst()).isEqualTo("g0");
		assertThat(order.getLast()).isEqualTo("g299");
	}
}
