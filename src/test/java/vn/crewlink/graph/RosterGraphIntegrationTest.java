package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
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
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.attendance.OvertimeMonthChanged;
import vn.crewlink.roster.ShiftSlotChanged;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Luồng end-to-end: ghi roster qua REST (Postgres) → domain event → projector Neo4j → truy vấn gợi ý thay ca,
 * chuỗi đổi ca vòng, báo cáo điểm đơn lẻ, đối soát. Dữ liệu OT tháng được đẩy qua {@link OvertimeMonthChanged}.
 */
class RosterGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {};

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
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
		transactions.executeWithoutResult(s -> publisher.publishEvent(new OvertimeMonthChanged(tenant, employee, day.getYear(),
				day.getMonthValue(), (int) Math.round(hours * 60), Instant.now())));
	}
	private void want(UUID employee, UUID slot) {
		var response = rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", employee, "slotId", slot)), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}
	private List<Map<String, Object>> get(String path) {
		var response = rest.exchange(path, HttpMethod.GET, auth(null), LIST);
		assertThat(response.getStatusCode()).as("%s", path).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}
	private Set<String> ids(List<Map<String, Object>> candidates) {
		return candidates.stream().map(c -> (String) c.get("employeeId")).collect(Collectors.toSet());
	}
	/** Chờ projector áp xong: ô ca có đủ số người xếp trong Neo4j. */
	private void awaitRostered(UUID slot, long members) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
				assertThat(count("MATCH (:Employee)-[r:ROSTERED]->(:ShiftSlot {id: $id}) RETURN count(r)", Map.of("id", slot.toString()))).isEqualTo(members));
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
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (e:Employee {id: $id}) RETURN count(e.otHoursMonth)", Map.of("id", e5.toString()))).isEqualTo(1));
		awaitRostered(target, 1);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (:Employee {tenantId: $t})-[r:HAS_SKILL]->(:Skill {id: $s}) RETURN count(r)", Map.of("t", tenant.toString(), "s", weld.toString()))).isEqualTo(8));

		String url = graph() + "/slots/" + target + "/replacements?absentEmployeeId=" + absent;
		Map<String, Object> body = rest.exchange(url, HttpMethod.GET, auth(null), MAP).getBody();
		@SuppressWarnings("unchecked") List<Map<String, Object>> candidates = (List<Map<String, Object>>) body.get("candidates");
		assertThat(ids(candidates)).containsExactlyInAnyOrder(e1.toString(), e6.toString());
		assertThat(candidates.getFirst()).containsEntry("employeeId", e6.toString()); // cùng OT 0 → kỹ năng cao hơn trước
		assertThat(body).containsEntry("otCapHours", 40.0);

		// 2.000 ứng viên "ma" chỉ có trong Neo4j (OT 10h, đủ kỹ năng) để đo thời gian trả top 5 trên đồ thị cỡ thật.
		String otKey = "otHours_" + String.format("%04d_%02d", day.getYear(), day.getMonthValue());
		try (var session = neo4j.session()) {
			session.run("UNWIND range(1, 2000) AS i CREATE (e:Employee {id: randomUUID(), tenantId: $t, ghost: $t}) SET e[$otKey] = 10.0 "
					+ "WITH e MATCH (s:Skill {id: $s}) CREATE (e)-[:HAS_SKILL {level: 3}]->(s)",
					Map.of("t", tenant.toString(), "otKey", otKey, "s", weld.toString())).consume();
		}
		try {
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
		finally {
			try (var session = neo4j.session()) {
				session.run("MATCH (e:Employee {ghost: $t}) DETACH DELETE e", Map.of("t", tenant.toString())).consume();
			}
		}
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
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			var cycles = get(url);
			assertThat(cycles).hasSize(1);
			assertThat(cycles.getFirst()).containsEntry("length", 3);
		});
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
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			var risks = get(graph() + "/skill-risks");
			assertThat(risks).hasSize(2);
			var first = risks.getFirst();
			assertThat(first).containsEntry("code", "RARE").containsEntry("singlePoint", true)
					.containsEntry("holders", 2).containsEntry("lines", 1).containsEntry("minQualifiedHolders", 1);
			assertThat(risks.get(1)).containsEntry("code", "COMMON").containsEntry("singlePoint", false).containsEntry("holders", 3);
			assertThat(((Number) first.get("betweenness")).doubleValue()).isGreaterThan(0.0);
		});
	}

	@Test void replayingTheSameEventDoesNotDuplicateNodesOrEdges() {
		UUID skill = skill("REPLAY");
		UUID line = line("RP_L1", Map.of(skill, 1));
		UUID member = employee("RPM");
		UUID slot = slot(line, day, "08:00", "16:00", Set.of(member));
		awaitRostered(slot, 1);
		var event = new ShiftSlotChanged(tenant, slot, line, day, at(day, "08:00"), at(day, "16:00"), Set.of(member), Instant.now().plusSeconds(60));
		for (int i = 0; i < 2; i++) transactions.executeWithoutResult(s -> publisher.publishEvent(event));
		long expectedAt = event.occurredAt().getEpochSecond() * 1_000_000_000L + event.occurredAt().getNano();
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (sl:ShiftSlot {id: $id}) WHERE sl.at = $at RETURN count(sl)", Map.of("id", slot.toString(), "at", expectedAt))).isEqualTo(1));
		assertThat(count("MATCH (sl:ShiftSlot {id: $id}) RETURN count(sl)", Map.of("id", slot.toString()))).isEqualTo(1);
		assertThat(count("MATCH (:Employee)-[r:ROSTERED]->(:ShiftSlot {id: $id}) RETURN count(r)", Map.of("id", slot.toString()))).isEqualTo(1);
		assertThat(count("MATCH (:ShiftSlot {id: $id})-[r:ON]->(:Line {id: $line}) RETURN count(r)", Map.of("id", slot.toString(), "line", line.toString()))).isEqualTo(1);
	}

	@Test void nightlyReconciliationRepairsDriftAndSecondRunIsClean() {
		UUID skill = skill("RECON");
		UUID line = line("RC_L1", Map.of(skill, 1));
		UUID member = employee("RCM");
		skills(member, Map.of(skill, 2));
		UUID slot = slot(line, day, "08:00", "16:00", Set.of(member));
		awaitRostered(slot, 1);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (:Employee {id: $e})-[r:HAS_SKILL]->(:Skill {id: $s}) RETURN count(r)", Map.of("e", member.toString(), "s", skill.toString()))).isEqualTo(1));
		var settle = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), MAP); // hấp thụ lệch sẵn có từ test khác
		assertThat(settle.getStatusCode()).isEqualTo(HttpStatus.OK);

		try (var session = neo4j.session()) { // làm lệch: mất node ca (cùng các cạnh) và dư một ô ca không có trong Postgres
			session.run("MATCH (sl:ShiftSlot {id: $id}) DETACH DELETE sl", Map.of("id", slot.toString())).consume();
			session.run("CREATE (:ShiftSlot {id: $id, tenantId: $t, at: 1})", Map.of("id", UUID.randomUUID().toString(), "t", tenant.toString())).consume();
		}
		var repaired = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), MAP);
		assertThat(repaired.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(((Number) repaired.getBody().get("driftBefore")).intValue()).isGreaterThanOrEqualTo(1);
		assertThat(count("MATCH (:Employee {id: $e})-[r:ROSTERED]->(:ShiftSlot {id: $id}) RETURN count(r)",
				Map.of("e", member.toString(), "id", slot.toString()))).isEqualTo(1);
		var clean = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), MAP);
		assertThat(((Number) clean.getBody().get("driftBefore")).intValue()).isZero();
	}

	@Test void errorsAre400Then401Then403Then404Then409() {
		UUID skill = skill("ERR");
		UUID line = line("ER_L1", Map.of(skill, 1));
		UUID owner = employee("ERO"), other = employee("ERX");
		UUID slot = slot(line, day, "08:00", "16:00", Set.of(owner));
		awaitRostered(slot, 1);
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

	@Test void startupCreatesUniquenessConstraintsAndIndexes() {
		try (var session = neo4j.session()) {
			Set<String> constraints = session.run("SHOW CONSTRAINTS YIELD name RETURN name").list(r -> r.get("name").asString()).stream().collect(Collectors.toSet());
			assertThat(constraints).contains("employee_tenant_id", "org_unit_tenant_id", "work_site_tenant_id", "skill_tenant_id", "line_tenant_id", "shift_slot_tenant_id")
					.doesNotContain("employee_id", "org_unit_id");
			Set<String> indexes = session.run("SHOW INDEXES YIELD name RETURN name").list(r -> r.get("name").asString()).stream().collect(Collectors.toSet());
			assertThat(indexes).contains("employee_tenant", "shift_slot_tenant_date", "employee_id_idx");
		}
	}

	@Test void compositeKeyAllowsSameIdInOtherTenantButRejectsSameTenantDuplicate() {
		String id = UUID.randomUUID().toString(), t1 = UUID.randomUUID().toString(), t2 = UUID.randomUUID().toString();
		try (var session = neo4j.session()) {
			session.run("CREATE (:Employee {tenantId: $t, id: $id})", Map.of("t", t1, "id", id)).consume();
			session.run("CREATE (:Employee {tenantId: $t, id: $id})", Map.of("t", t2, "id", id)).consume(); // tenant khác: được phép
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> session.run("CREATE (:Employee {tenantId: $t, id: $id})",
					Map.of("t", t1, "id", id)).consume()).isInstanceOf(org.neo4j.driver.exceptions.ClientException.class);
			session.run("MATCH (e:Employee {id: $id}) DETACH DELETE e", Map.of("id", id)).consume();
		}
	}

	@Test void legacyNodesWithoutTenantAreAdoptedInsteadOfDuplicated() {
		UUID employee = UUID.randomUUID(), unit = UUID.randomUUID();
		try (var session = neo4j.session()) { // node do phiên bản cũ tạo: không có tenantId, guard bằng occurredAt
			session.run("CREATE (:Employee {id: $e}), (:OrgUnit {id: $o, occurredAt: '2026-01-01T00:00:00Z'})", Map.of("e", employee.toString(), "o", unit.toString())).consume();
		}
		transactions.executeWithoutResult(s -> publisher.publishEvent(new vn.crewlink.employee.EmployeeAssignmentChanged(UUID.randomUUID(), tenant,
				employee, unit, null, null, null, "PRIMARY", day, null, Instant.now())));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (e:Employee {id: $e})-[r:ASSIGNED_TO]->(o:OrgUnit {id: $o}) WHERE e.tenantId = $t AND o.tenantId = $t RETURN count(r)",
				Map.of("e", employee.toString(), "o", unit.toString(), "t", tenant.toString()))).isEqualTo(1));
		assertThat(count("MATCH (e:Employee {id: $e}) RETURN count(e)", Map.of("e", employee.toString()))).isEqualTo(1);
		assertThat(count("MATCH (o:OrgUnit {id: $o}) RETURN count(o)", Map.of("o", unit.toString()))).isEqualTo(1);
	}

	@Test void withdrawnSwapWantLeavesTheGraphChain() {
		UUID s = skill("WD");
		UUID l1 = line("WD_L1", Map.of(s, 1)), l2 = line("WD_L2", Map.of(s, 1));
		UUID a = employee("WDA"), b = employee("WDB");
		skills(a, Map.of(s, 2)); skills(b, Map.of(s, 2));
		UUID s1 = slot(l1, day, "08:00", "16:00", Set.of(a)), s2 = slot(l2, day.plusDays(1), "08:00", "16:00", Set.of(b));
		want(a, s2);
		var wantB = rest.postForEntity(roster() + "/swap-wants", auth(Map.of("employeeId", b, "slotId", s1)), Map.class);
		String url = graph() + "/swap-cycles?from=" + day + "&to=" + day.plusDays(2) + "&maxLength=2";
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(get(url)).hasSize(1));
		var delete = rest.exchange(roster() + "/swap-wants/" + wantB.getBody().get("id"), HttpMethod.DELETE, auth(null), Void.class);
		assertThat(delete.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(get(url)).isEmpty());
	}
}
