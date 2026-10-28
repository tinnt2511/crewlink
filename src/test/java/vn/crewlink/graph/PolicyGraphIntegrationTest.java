package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.policy.PolicyChanged;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Chính sách theo cấp: Postgres (nguồn gốc, bộ phân giải tham chiếu) và Neo4j (read model) phải cho cùng kết quả. Dữ liệu tổ chức nạp thẳng
 * vào Postgres rồi chiếu sang đồ thị bằng đối soát; chính sách đi qua REST → event → projector.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class PolicyGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	private UUID tenant, level;
	private String token;
	private LocalDate today;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); level = UUID.randomUUID(); today = LocalDate.now();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "POL-" + tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		for (String code : new String[] {"POLICY_READ", "POLICY_CONFIGURE", "GRAPH_POLICY_QUERY", "GRAPH_RECONCILE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "policy");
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
				UUID.randomUUID(), user, HR, tenant, today.minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }

	private UUID unit(String code, UUID parent) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", id, tenant, code);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, ?, ?)", UUID.randomUUID(), id, parent, "ĐV " + code, PAST);
		return id;
	}
	private UUID position(UUID unit) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Vị trí', 50)", id, unit, level);
		return id;
	}
	private UUID employee(String code, UUID unit, UUID position) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, tenant, code, PAST);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)",
				UUID.randomUUID(), id, unit, position, PAST);
		return id;
	}
	private String policy() { return "/api/policy/tenants/" + tenant; }
	private String graph() { return "/api/graph/tenants/" + tenant + "/policies"; }
	private UUID newPolicy(String type, String name, Map<String, Object> value) {
		var r = rest.postForEntity(policy() + "/policies", auth(token, Map.of("type", type, "name", name, "value", value)), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.CREATED);
		return UUID.fromString((String) r.getBody().get("id"));
	}
	private ResponseEntity<Map> assignRaw(UUID policy, String targetType, UUID target, LocalDate from, LocalDate to) {
		Map<String, Object> body = new HashMap<>();
		body.put("targetType", targetType); body.put("targetId", target); body.put("effectiveFrom", from.toString()); body.put("effectiveTo", to == null ? null : to.toString());
		return rest.postForEntity(policy() + "/policies/" + policy + "/assignments", auth(token, body), Map.class);
	}
	private UUID assign(UUID policy, String targetType, UUID target) {
		var r = assignRaw(policy, targetType, target, PAST, null);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.CREATED);
		List<Map<String, Object>> list = (List<Map<String, Object>>) r.getBody().get("assignments");
		return UUID.fromString((String) list.get(list.size() - 1).get("id"));
	}
	private void end(UUID policy, UUID assignment, LocalDate to) {
		var r = rest.exchange(policy() + "/policies/" + policy + "/assignments/" + assignment + "/end", HttpMethod.PUT, auth(token, Map.of("effectiveTo", to.toString())), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.OK);
	}
	private ResponseEntity<Map> reference(UUID employee, String type, LocalDate date) {
		return rest.exchange(policy() + "/resolve?employeeId=" + employee + "&type=" + type + "&date=" + date, HttpMethod.GET, auth(token, null), Map.class);
	}
	private ResponseEntity<Map> viaGraph(UUID employee, String type, LocalDate date) {
		return rest.exchange(graph() + "/resolve?employeeId=" + employee + "&type=" + type + "&date=" + date, HttpMethod.GET, auth(token, null), Map.class);
	}
	private void reconcile() {
		assertThat(rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
	}
	/** Đồ thị phải trả đúng như bộ phân giải tham chiếu trên Postgres (kể cả khi không có chính sách nào: cùng 404). */
	private void awaitSame(UUID employee, String type, LocalDate date) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			var expected = reference(employee, type, date);
			var actual = viaGraph(employee, type, date);
			assertThat(actual.getStatusCode()).isEqualTo(expected.getStatusCode());
			if (expected.getStatusCode() == HttpStatus.OK) assertThat(actual.getBody()).isEqualTo(expected.getBody());
		});
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}

	@Test void mostSpecificLevelWinsAndEachLevelFallsBackToTheNextOneWithProvenance() {
		UUID root = unit("ROOT", null), div = unit("DIV", root), team = unit("TEAM", div);
		UUID posTeam = position(team), posDiv = position(div), posRoot = position(root);
		UUID e1 = employee("E1", team, posTeam), e2 = employee("E2", div, posDiv), e3 = employee("E3", root, posRoot);
		reconcile();                                                       // chiếu cây tổ chức, điều động, vị trí sang đồ thị
		UUID pTenant = newPolicy("OVERTIME", "Công ty", Map.of("weekdayMultiplier", 1.5)), pRoot = newPolicy("OVERTIME", "Gốc", Map.of("weekdayMultiplier", 1.6)),
				pDiv = newPolicy("OVERTIME", "Phòng", Map.of("weekdayMultiplier", 1.7)), pTeam = newPolicy("OVERTIME", "Tổ", Map.of("weekdayMultiplier", 1.8)),
				pPos = newPolicy("OVERTIME", "Vị trí", Map.of("weekdayMultiplier", 1.9)), pEmp = newPolicy("OVERTIME", "Cá nhân", Map.of("weekdayMultiplier", 2.0));
		assign(pTenant, "TENANT", tenant); assign(pRoot, "ORG_UNIT", root); assign(pDiv, "ORG_UNIT", div); assign(pTeam, "ORG_UNIT", team);
		UUID aPos = assign(pPos, "POSITION", posTeam); UUID aEmp = assign(pEmp, "EMPLOYEE", e1);
		UUID aTeam = assignmentOf(pTeam), aDiv = assignmentOf(pDiv), aRoot = assignmentOf(pRoot), aTenant = assignmentOf(pTenant);

		awaitSame(e1, "OVERTIME", today);
		var first = viaGraph(e1, "OVERTIME", today).getBody();
		assertThat(first).containsEntry("policyId", pEmp.toString()).containsEntry("name", "Cá nhân");
		assertThat((Map<String, Object>) first.get("value")).containsEntry("weekdayMultiplier", 2.0);
		var source = ((List<Map<String, Object>>) first.get("candidates")).getFirst();       // nguồn gốc: cấp nào, đối tượng nào, từ ngày nào
		assertThat(source).containsEntry("level", "EMPLOYEE").containsEntry("targetId", e1.toString()).containsEntry("effectiveFrom", PAST.toString()).containsEntry("assignmentId", aEmp.toString());
		assertThat(((List<?>) first.get("candidates"))).hasSize(6);        // cả 6 lượt gán đều hiệu lực; thứ tự = cụ thể nhất trước
		assertThat(((List<Map<String, Object>>) first.get("candidates")).stream().map(c -> (String) c.get("level")).toList())
				.containsExactly("EMPLOYEE", "POSITION", "ORG_UNIT", "ORG_UNIT", "ORG_UNIT", "TENANT");
		awaitSame(e2, "OVERTIME", today); awaitSame(e3, "OVERTIME", today);
		assertThat(viaGraph(e2, "OVERTIME", today).getBody()).containsEntry("policyId", pDiv.toString());      // e2: đơn vị của chính mình
		assertThat(viaGraph(e3, "OVERTIME", today).getBody()).containsEntry("policyId", pRoot.toString());

		// Lần lượt gỡ từng cấp: cá nhân > vị trí > đơn vị gần nhất > đơn vị cha ... > công ty.
		end(pEmp, aEmp, today); awaitSame(e1, "OVERTIME", today);
		assertThat(viaGraph(e1, "OVERTIME", today).getBody()).containsEntry("policyId", pPos.toString());
		end(pPos, aPos, today); awaitSame(e1, "OVERTIME", today);
		assertThat(viaGraph(e1, "OVERTIME", today).getBody()).containsEntry("policyId", pTeam.toString());
		end(pTeam, aTeam, today); awaitSame(e1, "OVERTIME", today);
		var viaDiv = viaGraph(e1, "OVERTIME", today).getBody();
		assertThat(viaDiv).containsEntry("policyId", pDiv.toString());
		assertThat(((List<Map<String, Object>>) viaDiv.get("candidates")).getFirst()).containsEntry("level", "ORG_UNIT").containsEntry("depth", 1);
		end(pDiv, aDiv, today); awaitSame(e1, "OVERTIME", today);
		assertThat(((List<Map<String, Object>>) viaGraph(e1, "OVERTIME", today).getBody().get("candidates")).getFirst()).containsEntry("depth", 2);
		end(pRoot, aRoot, today); awaitSame(e1, "OVERTIME", today);
		assertThat(((List<Map<String, Object>>) viaGraph(e1, "OVERTIME", today).getBody().get("candidates")).getFirst()).containsEntry("level", "TENANT");
		end(pTenant, aTenant, today); awaitSame(e1, "OVERTIME", today);
		assertThat(viaGraph(e1, "OVERTIME", today).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// Ngày trước khi gỡ vẫn ra chính sách cũ (hiệu lực theo ngày).
		awaitSame(e1, "OVERTIME", today.minusDays(1));
		assertThat(viaGraph(e1, "OVERTIME", today.minusDays(1)).getBody()).containsEntry("policyId", pEmp.toString());
	}
	private UUID assignmentOf(UUID policyId) {
		var r = rest.exchange(policy() + "/policies/" + policyId, HttpMethod.GET, auth(token, null), Map.class).getBody();
		return UUID.fromString((String) ((List<Map<String, Object>>) r.get("assignments")).getFirst().get("id"));
	}

	@Test void futureAndExpiredAssignmentsApplyOnlyOnTheirOwnDates() {
		UUID team = unit("TEAM", null); UUID e = employee("EF", team, position(team));
		reconcile();
		UUID base = newPolicy("SALARY", "Nền", Map.of("multiplier", 1)), future = newPolicy("SALARY", "Tương lai", Map.of("multiplier", 2)), expired = newPolicy("LEAVE", "Hết hạn", Map.of("annualDays", 12));
		assertThat(assignRaw(base, "TENANT", tenant, PAST, null).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(assignRaw(future, "EMPLOYEE", e, today.plusDays(10), null).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(assignRaw(expired, "TENANT", tenant, today.minusDays(60), today.minusDays(30)).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		for (LocalDate d : List.of(today, today.plusDays(9), today.plusDays(10), today.plusDays(30), today.minusDays(45), today.minusDays(30))) {
			awaitSame(e, "SALARY", d); awaitSame(e, "LEAVE", d);
		}
		assertThat(viaGraph(e, "SALARY", today).getBody()).containsEntry("policyId", base.toString());
		assertThat(viaGraph(e, "SALARY", today.plusDays(10)).getBody()).containsEntry("policyId", future.toString());
		assertThat(viaGraph(e, "LEAVE", today.minusDays(45)).getBody()).containsEntry("policyId", expired.toString());
		assertThat(viaGraph(e, "LEAVE", today.minusDays(30)).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);      // đầu mút phải loại trừ
		assertThat(viaGraph(e, "LEAVE", today).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void graphAgreesWithThePostgresReferenceResolverOnARandomDataset() {
		Random random = new Random(57);
		List<UUID> units = new ArrayList<>(); List<Integer> depth = new ArrayList<>();
		units.add(unit("U0", null)); depth.add(0);
		for (int i = 1; i < 25; i++) {
			int parent = random.nextInt(units.size());
			if (depth.get(parent) >= 5) parent = 0;
			units.add(unit("U" + i, units.get(parent))); depth.add(depth.get(parent) + 1);
		}
		List<UUID> positions = new ArrayList<>(); for (int i = 0; i < 10; i++) positions.add(position(units.get(random.nextInt(units.size()))));
		List<UUID> employees = new ArrayList<>();
		for (int i = 0; i < 30; i++) employees.add(employee("R" + i, units.get(random.nextInt(units.size())), positions.get(random.nextInt(positions.size()))));
		String[] types = {"OVERTIME", "LEAVE"};
		LocalDate[] starts = {today.minusDays(60), today.minusDays(10), today.plusDays(10)};
		LocalDate[] ends = {null, today.minusDays(5), today.plusDays(20)};
		int created = 0;
		for (String type : types)
			for (int p = 0; p < 12; p++) {
				UUID policy = newPolicy(type, type + p, Map.of(vn.crewlink.policy.PolicyTypes.VALUE_KEYS.get(type).iterator().next(), p));
				for (int a = 0; a < 4; a++) {
					int kind = random.nextInt(4);
					String targetType = new String[] {"EMPLOYEE", "POSITION", "ORG_UNIT", "TENANT"}[kind];
					UUID target = switch (kind) { case 0 -> employees.get(random.nextInt(employees.size())); case 1 -> positions.get(random.nextInt(positions.size()));
						case 2 -> units.get(random.nextInt(units.size())); default -> tenant; };
					LocalDate from = starts[random.nextInt(3)], to = ends[random.nextInt(3)];
					if (to != null && !to.isAfter(from)) to = null;
					var r = assignRaw(policy, targetType, target, from, to);
					assertThat(r.getStatusCode()).isIn(HttpStatus.CREATED, HttpStatus.CONFLICT);   // 409: chồng lấn cùng loại trên cùng đối tượng
					if (r.getStatusCode() == HttpStatus.CREATED) created++;
				}
			}
		assertThat(created).isGreaterThan(40);
		reconcile();
		int compared = 0, found = 0;
		for (UUID employee : employees)
			for (String type : types)
				for (LocalDate date : List.of(today.minusDays(30), today, today.plusDays(15))) {
					awaitSame(employee, type, date);
					compared++;
					if (reference(employee, type, date).getStatusCode() == HttpStatus.OK) found++;
				}
		assertThat(compared).isEqualTo(180);
		assertThat(found).as("bộ dữ liệu phải có đủ ca có chính sách để so sánh có nghĩa").isGreaterThan(60);
	}

	@Test void validationAndPermissionErrors() {
		UUID team = unit("TEAM", null); UUID e = employee("EV", team, position(team));
		UUID p1 = newPolicy("SALARY", "A", Map.of()), p2 = newPolicy("SALARY", "B", Map.of());
		// 400
		assertThat(rest.postForEntity(policy() + "/policies", auth(token, Map.of("type", "BOGUS", "name", "x")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(assignRaw(p1, "TENANT", tenant, today, today.minusDays(1)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(assignRaw(p1, "ORG_UNIT", null, today, null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/resolve?employeeId=" + e + "&type=BOGUS", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		// 409: trùng tên cùng loại; chồng lấn cùng loại cùng đối tượng; kéo dài hiệu lực
		assertThat(rest.postForEntity(policy() + "/policies", auth(token, Map.of("type", "SALARY", "name", "A")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		UUID a1 = assign(p1, "EMPLOYEE", e);
		assertThat(assignRaw(p2, "EMPLOYEE", e, today, null).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		end(p1, a1, today.plusDays(5));
		var extend = rest.exchange(policy() + "/policies/" + p1 + "/assignments/" + a1 + "/end", HttpMethod.PUT, auth(token, Map.of("effectiveTo", today.plusDays(9).toString())), Map.class);
		assertThat(extend.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(assignRaw(p2, "EMPLOYEE", e, today.plusDays(5), null).getStatusCode()).isEqualTo(HttpStatus.CREATED);   // nối tiếp ngay sau khi p1 kết thúc: không chồng lấn
		// 401 / 403 / 404
		assertThat(rest.exchange(policy() + "/policies", HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		String nobody = login(false);
		assertThat(rest.exchange(policy() + "/policies", HttpMethod.GET, auth(nobody, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/resolve?employeeId=" + e + "&type=SALARY", HttpMethod.GET, auth(nobody, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(policy() + "/policies/" + UUID.randomUUID(), HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(assignRaw(UUID.randomUUID(), "TENANT", tenant, today, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(assignRaw(p1, "EMPLOYEE", UUID.randomUUID(), today, null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		UUID foreign = UUID.randomUUID(), outsider = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Khác')", foreign, "POL-F-" + foreign);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'FX', 'NV khác', ?, 'ACTIVE')", outsider, foreign, PAST);
		assertThat(assignRaw(p1, "EMPLOYEE", outsider, today.plusDays(50), null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(policy() + "/resolve?employeeId=" + outsider + "&type=SALARY", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/resolve?employeeId=" + outsider + "&type=SALARY", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void replayingPolicyChangedKeepsTheGraphUnchangedAndDropsStaleEdges() {
		UUID team = unit("TEAM", null); UUID e = employee("EP", team, position(team));
		UUID policy = newPolicy("ALLOWANCE", "Phụ cấp", Map.of("amount", 500000));
		UUID a1 = assign(policy, "EMPLOYEE", e);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count("MATCH (:Policy {tenantId: $t, id: $p})-[r:APPLIES_TO]->() RETURN count(r)", Map.of("t", tenant.toString(), "p", policy.toString()))).isEqualTo(1));
		UUID a2 = assign(policy, "TENANT", tenant);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count("MATCH (:Policy {tenantId: $t, id: $p})-[r:APPLIES_TO]->() RETURN count(r)", Map.of("t", tenant.toString(), "p", policy.toString()))).isEqualTo(2));
		var later = Instant.now().plusSeconds(60);
		var event = new PolicyChanged(tenant, policy, "ALLOWANCE", "Phụ cấp", Map.of("amount", 500000), List.of(
				new PolicyChanged.Assignment(a1, "EMPLOYEE", e, PAST, null)), later);   // chỉ còn một lượt gán: lượt TENANT phải biến mất
		for (int i = 0; i < 2; i++) transactions.executeWithoutResult(s -> publisher.publishEvent(event));
		long at = later.getEpochSecond() * 1_000_000_000L + later.getNano();
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count("MATCH (p:Policy {tenantId: $t, id: $p}) WHERE p.at = $at RETURN count(p)", Map.of("t", tenant.toString(), "p", policy.toString(), "at", at))).isEqualTo(1));
		assertThat(count("MATCH (:Policy {tenantId: $t, id: $p})-[r:APPLIES_TO]->() RETURN count(r)", Map.of("t", tenant.toString(), "p", policy.toString()))).isEqualTo(1);
		assertThat(count("MATCH (:Policy {tenantId: $t, id: $p})-[r:APPLIES_TO {assignmentId: $a}]->() RETURN count(r)", Map.of("t", tenant.toString(), "p", policy.toString(), "a", a2.toString()))).isZero();
		assertThat(count("MATCH (p:Policy {tenantId: $t, id: $p}) RETURN count(p)", Map.of("t", tenant.toString(), "p", policy.toString()))).isEqualTo(1);
		// Sự kiện giả ở tương lai (+60 giây) cố ý lệch với Postgres; gỡ node để các test khác (đối soát) không thấy lệch tồn tại mãi vì guard `at`.
		try (var session = neo4j.session()) { session.run("MATCH (p:Policy {tenantId: $t, id: $p}) DETACH DELETE p", Map.of("t", tenant.toString(), "p", policy.toString())).consume(); }
	}
	@Test void coverageCountsEmployeesCoveredByATenantWidePolicy() {
		UUID team = unit("TEAM", null); UUID e = employee("EC", team, position(team));
		UUID policy = newPolicy("OVERTIME", "Toàn công ty", Map.of("weekdayMultiplier", 1.5));
		assign(policy, "TENANT", tenant);
		reconcile();
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			var coverage = rest.exchange(graph() + "/coverage?type=OVERTIME", HttpMethod.GET, auth(token, null), Map.class);
			assertThat(coverage.getStatusCode()).isEqualTo(HttpStatus.OK);
			Map<String, Object> byLevel = (Map<String, Object>) coverage.getBody().get("byLevel");
			assertThat(((Number) byLevel.get("TENANT")).intValue()).as("%s", coverage.getBody()).isGreaterThanOrEqualTo(1);
			assertThat(((Number) coverage.getBody().get("uncovered")).intValue()).isZero();
		});
	}
}
