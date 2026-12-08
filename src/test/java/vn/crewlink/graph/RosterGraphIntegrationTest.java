package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/** Luồng end-to-end: ghi roster qua REST (Postgres) → truy vấn gợi ý thay ca, chuỗi đổi ca vòng, báo cáo điểm đơn lẻ. OT tháng lấy từ công ngày. */
class RosterGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant;
	private String token;
	private LocalDate day;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		day = LocalDate.now(ZONE).plusMonths(1).withDayOfMonth(10);
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "ROS-" + tenant);
		for (String code : new String[] {"ROSTER_READ", "ROSTER_CONFIGURE", "ROSTER_SWAP", "GRAPH_ROSTER_QUERY", "GRAPH_RECONCILE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "roster");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		token = login(true);
	}

	private String login(boolean withRole) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		if (withRole)
			jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
					UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { return auth(token, body); }
	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); if (jwt != null) headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}
	private String roster() { return "/api/roster/tenants/" + tenant; }
	private String graph() { return "/api/graph/tenants/" + tenant + "/roster"; }

	private UUID employee(String code, String status) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, ?)",
				id, tenant, code, "Nhân viên " + code, LocalDate.of(2020, 1, 1), status);
		return id;
	}
	private UUID employee(String code) { return employee(code, "ACTIVE"); }
	private UUID post(String path, Object body) {
		var response = rest.postForEntity(path, auth(body), Map.class);
		assertThat(response.getStatusCode()).as("%s %s", path, response.getBody()).isEqualTo(HttpStatus.CREATED);
		return UUID.fromString((String) response.getBody().get("id"));
	}
	private UUID skill(String code) { return post(roster() + "/skills", Map.of("code", code, "name", "Kỹ năng " + code)); }
	private UUID line(String code, Map<UUID, Integer> requires) {
		List<Map<String, Object>> reqs = new ArrayList<>();
		requires.forEach((skill, level) -> reqs.add(Map.of("skillId", skill, "minLevel", level)));
		return post(roster() + "/lines", Map.of("code", code, "name", "Dây chuyền " + code, "requirements", reqs));
	}
	private void skills(UUID employee, Map<UUID, Integer> levels) {
		var response = rest.exchange(roster() + "/employees/" + employee + "/skills", HttpMethod.PUT, auth(Map.of("levels", levels)), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
	}
	private Instant at(LocalDate date, String time) { return date.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant(); }
	private UUID slot(UUID line, LocalDate date, String from, String to, Set<UUID> members) {
		return post(roster() + "/slots", Map.of("lineId", line, "workDate", date.toString(), "startAt", at(date, from).toString(),
				"endAt", at(date, to).toString(), "memberIds", members));
	}
	private void overtime(UUID employee, double hours) {
		jdbc.update("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, day_type, status, work_code, calc_version, ot_weekday_minutes, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, 'WORKDAY', 'PRESENT', 'X', 1, ?, now(), now())", UUID.randomUUID(), tenant, employee, day, (int) Math.round(hours * 60));
	}
	private void want(UUID employee, UUID slot) {
		var response = rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", employee, "slotId", slot)), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
	}
	private List<Map<String, Object>> get(String path) {
		var response = rest.exchange(path, HttpMethod.GET, auth(null), LIST);
		assertThat(response.getStatusCode()).as("%s", path).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}
	private Set<String> ids(List<Map<String, Object>> candidates) {
		return candidates.stream().map(c -> (String) c.get("employeeId")).collect(Collectors.toSet());
	}
	@Test void suggestionsRespectSkillOverlapRestOvertimeAndStatusAndAreFast() {
		UUID weld = skill("WELD");
		UUID lineA = line("LINE_A", Map.of(weld, 3)), lineB = line("LINE_B", Map.of());
		UUID absent = employee("E0"), e1 = employee("E1"), e2 = employee("E2"), e3 = employee("E3"), e4 = employee("E4"),
				e5 = employee("E5"), e6 = employee("E6"), e7 = employee("E7", "TERMINATED");
		for (var entry : Map.of(absent, 3, e1, 3, e2, 2, e3, 4, e4, 3, e5, 3, e6, 5, e7, 3).entrySet()) skills(entry.getKey(), Map.of(weld, entry.getValue()));
		UUID target = slot(lineA, day, "08:00", "16:00", Set.of(absent));
		slot(lineB, day, "10:00", "14:00", Set.of(e3));                       // e3 trùng giờ
		slot(lineB, day.minusDays(1), "20:00", "23:59", Set.of(e4));          // e4 nghỉ < 12h trước ca
		overtime(e5, 39.5);                                                    // e5 làm thêm ca 8h sẽ vượt trần 40h

		String url = graph() + "/slots/" + target + "/replacements?absentEmployeeId=" + absent;
		Map<String, Object> body = rest.exchange(url, HttpMethod.GET, auth(null), MAP).getBody();
		@SuppressWarnings("unchecked") List<Map<String, Object>> candidates = (List<Map<String, Object>>) body.get("candidates");
		assertThat(ids(candidates)).containsExactlyInAnyOrder(e1.toString(), e6.toString());
		assertThat(candidates.getFirst()).containsEntry("employeeId", e6.toString()); // cùng OT 0 → kỹ năng cao hơn trước
		assertThat(body).containsEntry("otCapHours", 40.0);

		// 2.000 ứng viên "ma" (OT 10h, đủ kỹ năng) để đo thời gian trả top 5 trên dữ liệu cỡ thật.
		List<Object[]> people = new ArrayList<>(), profiles = new ArrayList<>(), levels = new ArrayList<>(), overtime = new ArrayList<>();
		for (int i = 0; i < 2000; i++) {
			UUID id = UUID.randomUUID(), profile = UUID.randomUUID();
			people.add(new Object[] { id, tenant, "GH" + i + "-" + id.toString().substring(0, 6), LocalDate.of(2020, 1, 1) });
			profiles.add(new Object[] { profile, tenant, id });
			levels.add(new Object[] { profile, weld });
			overtime.add(new Object[] { UUID.randomUUID(), tenant, id, day });
		}
		jdbc.batchUpdate("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'Ghost', ?, 'ACTIVE')", people);
		jdbc.batchUpdate("INSERT INTO roster_employee_skill_profiles (id, tenant_id, employee_id, created_at, updated_at) VALUES (?, ?, ?, now(), now())", profiles);
		jdbc.batchUpdate("INSERT INTO roster_employee_skills (profile_id, skill_id, level) VALUES (?, ?, 3)", levels);
		jdbc.batchUpdate("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, day_type, status, work_code, calc_version, ot_weekday_minutes, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, 'WORKDAY', 'PRESENT', 'X', 1, 600, now(), now())", overtime);
		for (int i = 0; i < 2; i++) rest.exchange(url, HttpMethod.GET, auth(null), MAP); // làm nóng JIT/cache
		long worst = 0;
		for (int i = 0; i < 5; i++) {
			long start = System.nanoTime();
			var response = rest.exchange(url, HttpMethod.GET, auth(null), MAP);
			worst = Math.max(worst, (System.nanoTime() - start) / 1_000_000);
			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		}
		assertThat(worst).as("top 5 thay thế phải ≤ 300 ms").isLessThanOrEqualTo(300);
	}

	@Test void threePersonSwapCycleIsFoundAndChainMissingSkillIsRejected() {
		UUID s = skill("PRESS"), t = skill("CNC");
		UUID l1 = line("C_L1", Map.of(s, 2)), l2 = line("C_L2", Map.of(s, 2)), l3 = line("C_L3", Map.of(s, 2));
		UUID a = employee("CA"), b = employee("CB"), c = employee("CC");
		for (UUID e : List.of(a, b, c)) skills(e, Map.of(s, 3));
		UUID s1 = slot(l1, day, "08:00", "16:00", Set.of(a)), s2 = slot(l2, day.plusDays(1), "08:00", "16:00", Set.of(b)),
				s3 = slot(l3, day.plusDays(2), "08:00", "16:00", Set.of(c));
		want(a, s2); want(b, s3); want(c, s1);

		// Nhóm thứ hai: z thiếu kỹ năng CNC của ô ca mình sẽ nhận → chuỗi bị loại.
		UUID m1 = line("C_M1", Map.of(t, 2)), m2 = line("C_M2", Map.of(s, 2)), m3 = line("C_M3", Map.of(s, 2));
		UUID x = employee("CX"), y = employee("CY"), z = employee("CZ");
		skills(x, Map.of(s, 3, t, 3)); skills(y, Map.of(s, 3, t, 3)); skills(z, Map.of(s, 3));
		UUID t1 = slot(m1, day.plusDays(5), "08:00", "16:00", Set.of(x)), t2 = slot(m2, day.plusDays(6), "08:00", "16:00", Set.of(y)),
				t3 = slot(m3, day.plusDays(7), "08:00", "16:00", Set.of(z));
		want(x, t2); want(y, t3); want(z, t1);

		String url = graph() + "/swap-cycles?from=" + day + "&to=" + day.plusDays(10);
		var cycles = get(url);
		assertThat(cycles).hasSize(1);
		assertThat(cycles.getFirst()).containsEntry("length", 3);
		@SuppressWarnings("unchecked") List<Map<String, Object>> steps = (List<Map<String, Object>>) get(url).getFirst().get("steps");
		assertThat(steps.stream().map(step -> (String) step.get("employeeId")).collect(Collectors.toSet()))
				.containsExactlyInAnyOrder(a.toString(), b.toString(), c.toString());
		// mỗi người nhận đúng ô ca của người kế tiếp (a giữ s1 và nhận s2)
		var stepA = steps.stream().filter(step -> step.get("employeeId").equals(a.toString())).findFirst().orElseThrow();
		assertThat(stepA).containsEntry("givesSlotId", s1.toString()).containsEntry("receivesSlotId", s2.toString());
		assertThat(get(url + "&maxLength=2")).isEmpty();
		assertThat(get(url + "&employeeId=" + x)).isEmpty();
		assertThat(s3).isNotNull();
	}

	@Test void singlePointSkillIsFlaggedWithDegreeAndBetweenness() {
		UUID rare = skill("RARE"), common = skill("COMMON");
		UUID line = line("R_L1", Map.of(rare, 3, common, 2));
		UUID p1 = employee("RP1"), p2 = employee("RP2"), p3 = employee("RP3");
		skills(p1, Map.of(rare, 3, common, 2)); skills(p2, Map.of(common, 4)); skills(p3, Map.of(common, 5, rare, 1));
		assertThat(line).isNotNull();
		var risks = get(graph() + "/skill-risks");
		assertThat(risks).hasSize(2);
		var first = risks.getFirst();
		assertThat(first).containsEntry("code", "RARE").containsEntry("singlePoint", true)
				.containsEntry("holders", 2).containsEntry("lines", 1).containsEntry("minQualifiedHolders", 1);
		assertThat(risks.get(1)).containsEntry("code", "COMMON").containsEntry("singlePoint", false).containsEntry("holders", 3);
		assertThat(((Number) first.get("betweenness")).doubleValue()).isGreaterThan(0.0);
	}

	@Test void errorsAre400Then401Then403Then404Then409() {
		UUID skill = skill("ERR");
		UUID line = line("ER_L1", Map.of(skill, 1));
		UUID owner = employee("ERO"), other = employee("ERX");
		UUID slot = slot(line, day, "08:00", "16:00", Set.of(owner));
		// 400: dữ liệu sai
		assertThat(rest.postForEntity(roster() + "/skills", auth(Map.of("code", "bad code", "name", "x")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.postForEntity(roster() + "/slots", auth(Map.of("lineId", line, "workDate", day.toString(), "startAt", at(day, "16:00").toString(),
				"endAt", at(day, "08:00").toString())), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/slots/" + slot + "/replacements?limit=0", HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/swap-cycles?from=" + day + "&to=" + day + "&maxLength=5", HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		// 401: không token
		assertThat(rest.exchange(graph() + "/skill-risks", HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		// 403: có đăng nhập nhưng không có quyền
		String nobody = login(false);
		assertThat(rest.exchange(graph() + "/skill-risks", HttpMethod.GET, auth(nobody, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity(roster() + "/skills", auth(nobody, Map.of("code", "NOPE", "name", "x")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		// 404: ô ca không tồn tại trong đồ thị / Postgres
		assertThat(rest.exchange(graph() + "/slots/" + UUID.randomUUID() + "/replacements", HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", other, "slotId", UUID.randomUUID())), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		// 409: đã thuộc ô ca / nguyện vọng trùng
		assertThat(rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", owner, "slotId", slot)), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		want(other, slot);
		assertThat(rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", other, "slotId", slot)), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.postForEntity(roster() + "/skills", auth(Map.of("code", "ERR", "name", "trùng")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}

	@Test void withdrawnSwapWantLeavesTheChain() {
		UUID s = skill("WD");
		UUID l1 = line("WD_L1", Map.of(s, 1)), l2 = line("WD_L2", Map.of(s, 1));
		UUID a = employee("WDA"), b = employee("WDB");
		skills(a, Map.of(s, 2)); skills(b, Map.of(s, 2));
		UUID s1 = slot(l1, day, "08:00", "16:00", Set.of(a)), s2 = slot(l2, day.plusDays(1), "08:00", "16:00", Set.of(b));
		want(a, s2);
		var wantB = rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", b, "slotId", s1)), Map.class);
		String url = graph() + "/swap-cycles?from=" + day + "&to=" + day.plusDays(2) + "&maxLength=2";
		assertThat(get(url)).hasSize(1);
		var delete = rest.exchange(roster() + "/swap-wants/" + wantB.getBody().get("id"), HttpMethod.DELETE, auth(null), Void.class);
		assertThat(delete.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(get(url)).isEmpty();
	}
}
