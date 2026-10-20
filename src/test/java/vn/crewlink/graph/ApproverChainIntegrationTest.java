package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.leave.LeaveKinds;
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.support.AbstractIntegrationTest;
import vn.crewlink.workflow.DelegationChanged;

/** Chuỗi người duyệt động: cây tổ chức, điều chuyển tạm, nghỉ phép, ủy quyền; dữ liệu đẩy qua đúng các domain event. */
class ApproverChainIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	private UUID tenant;
	private String token;
	private LocalDate today;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); today = LocalDate.now();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "APR-" + tenant);
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'GRAPH_APPROVER_QUERY', 'GRAPH_APPROVER_QUERY', 'graph') ON CONFLICT (code) DO NOTHING", UUID.randomUUID());
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'GRAPH_APPROVER_QUERY'", UUID.class);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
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

	private UUID employee(String code, String status) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, ?)", id, tenant, code, "NV " + code, PAST, status);
		return id;
	}
	private UUID employee(String code) { return employee(code, "ACTIVE"); }
	/** Tài khoản gắn nhân viên, để DelegationChanged (theo user) quy về nhân viên. */
	private UUID userOf(UUID employee) {
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, 'x', ?, 'ACTIVE')",
				user, "08" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L)), employee);
		return user;
	}
	private void publish(Object event) { transactions.executeWithoutResult(s -> publisher.publishEvent(event)); }
	private UUID unit(String code, UUID parent, UUID head) {
		UUID id = UUID.randomUUID();
		publish(new OrgUnitChanged(id, tenant, code, UUID.randomUUID(), parent, "Đơn vị " + code, head, PAST, null, Instant.now()));
		return id;
	}
	private void assign(UUID employee, UUID unit, LocalDate from) {
		publish(new EmployeeAssignmentChanged(UUID.randomUUID(), tenant, employee, unit, null, null, null, "PRIMARY", from, null, Instant.now()));
	}
	private void awaitAssigned(UUID employee, UUID unit) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count("MATCH (:Employee {tenantId: $t, id: $e})-[r:ASSIGNED_TO]->(:OrgUnit {id: $u}) RETURN count(r)",
				Map.of("t", tenant.toString(), "e", employee.toString(), "u", unit.toString()))).isEqualTo(1));
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}
	@SuppressWarnings("unchecked")
	private List<String> chain(UUID employee, LocalDate date, int levels) {
		var response = rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + employee + "&date=" + date + "&levels=" + levels,
				HttpMethod.GET, auth(token, null), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
		return ((List<Map<String, Object>>) response.getBody().get("approvers")).stream().map(a -> (String) a.get("approverEmployeeId")).toList();
	}
	@SuppressWarnings("unchecked")
	private Map<String, Object> firstStep(UUID employee, LocalDate date) {
		return ((List<Map<String, Object>>) rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + employee + "&date=" + date + "&levels=1",
				HttpMethod.GET, auth(token, null), Map.class).getBody().get("approvers")).getFirst();
	}
	private void awaitChain(UUID employee, LocalDate date, int levels, List<UUID> expected) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(chain(employee, date, levels)).containsExactlyElementsOf(expected.stream().map(UUID::toString).toList()));
	}

	@Test void climbsOverUnitsWithoutManagerAndSkipsRequesterWhoIsHead() {
		UUID hRoot = employee("HR1"), hDiv = employee("HD1"), x = employee("X1");
		UUID root = unit("ROOT", null, hRoot), div = unit("DIV", root, hDiv), team = unit("TEAM", div, null);
		assign(x, team, PAST); awaitAssigned(x, team);
		awaitChain(x, today, 3, List.of(hDiv, hRoot));                       // TEAM không có trưởng → leo lên DIV rồi ROOT
		assertThat(chain(x, today, 1)).containsExactly(hDiv.toString());     // chỉ N cấp
		UUID headX = unit("TEAM2", div, x); assign(x, headX, today.plusDays(1)); // x là trưởng đơn vị mình → không tự duyệt
		awaitChain(x, today.plusDays(1), 3, List.of(hDiv, hRoot));
		Map<String, Object> step = firstStep(x, today);
		assertThat(step).containsEntry("delegated", false).containsEntry("level", 1);
	}

	@Test void temporaryTransferUsesReceivingUnitAndPastDatesStillUseOldUnit() {
		UUID hRoot = employee("HR2"), hTeam = employee("HT2"), hTemp = employee("HP2"), x = employee("X2");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam), temp = unit("TEMP", root, hTemp);
		assign(x, team, PAST); awaitAssigned(x, team);
		awaitChain(x, today, 2, List.of(hTeam, hRoot));
		publish(new EmployeeAssignmentChanged(UUID.randomUUID(), tenant, x, temp, null, null, null, "TEMPORARY", today, today.plusDays(30), Instant.now()));
		awaitAssigned(x, temp);
		awaitChain(x, today, 2, List.of(hTemp, hRoot));                      // theo đơn vị nhận
		awaitChain(x, today.minusDays(1), 2, List.of(hTeam, hRoot));         // trước ngày điều chuyển vẫn theo đơn vị cũ (đã đóng)
		// Hết hạn điều chuyển tạm (không còn điều động nào hiệu lực) → không xác định được đơn vị.
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + x + "&date=" + today.plusDays(31), HttpMethod.GET,
				auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void managerOnLeaveIsReplacedByDelegateAndSkippedWithoutOne() {
		UUID hRoot = employee("HR3"), hTeam = employee("HT3"), delegate = employee("DG3"), x = employee("X3");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		assign(x, team, PAST); awaitAssigned(x, team);
		awaitChain(x, today, 2, List.of(hTeam, hRoot));
		publish(new LeaveDecided(tenant, hTeam, LeaveKinds.ANNUAL, today, today.plusDays(2), "APPROVED", Instant.now()));
		awaitChain(x, today, 2, List.of(hRoot));                             // trưởng nghỉ, chưa có ủy quyền → bỏ qua
		UUID delegation = UUID.randomUUID();
		publish(new DelegationChanged(tenant, delegation, userOf(hTeam), userOf(delegate), today, today.plusDays(2), false, Instant.now()));
		awaitChain(x, today, 2, List.of(delegate, hRoot));                   // trưởng nghỉ → người được ủy quyền
		Map<String, Object> step = firstStep(x, today);
		assertThat(step).containsEntry("delegated", true).containsEntry("managerEmployeeId", hTeam.toString()).containsEntry("delegationId", delegation.toString());
		awaitChain(x, today.plusDays(3), 2, List.of(hTeam, hRoot));          // hết nghỉ và hết ủy quyền → trưởng
	}

	@Test void revokedDelegationAndInvalidDelegatesFallBackToManager() {
		UUID hRoot = employee("HR4"), hTeam = employee("HT4"), gone = employee("GN4", "TERMINATED"), x = employee("X4");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		assign(x, team, PAST); awaitAssigned(x, team);
		UUID userManager = userOf(hTeam), userGone = userOf(gone), revoked = UUID.randomUUID(), toGone = UUID.randomUUID();
		UUID userDelegate = userOf(employee("DG4"));
		publish(new DelegationChanged(tenant, revoked, userManager, userDelegate, today, null, false, Instant.now()));
		publish(new DelegationChanged(tenant, revoked, userManager, userDelegate, today, null, true, Instant.now().plusSeconds(5)));
		awaitChain(x, today, 1, List.of(hTeam));                             // ủy quyền đã thu hồi → vẫn trưởng
		publish(new DelegationChanged(tenant, toGone, userManager, userGone, today, null, false, Instant.now()));
		await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(chain(x, today, 1)).containsExactly(hTeam.toString())); // người thay đã nghỉ việc
		// Người thay là chính người đề nghị: bỏ qua, quay về trưởng.
		publish(new DelegationChanged(tenant, UUID.randomUUID(), userManager, userOf(x), today, null, false, Instant.now()));
		await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(chain(x, today, 1)).containsExactly(hTeam.toString()));
	}

	@Test void samePersonManagingConsecutiveLevelsAppearsOnce() {
		UUID boss = employee("BS5"), x = employee("X5");
		UUID root = unit("ROOT", null, boss), div = unit("DIV", root, boss), team = unit("TEAM", div, null);
		assign(x, team, PAST); awaitAssigned(x, team);
		awaitChain(x, today, 3, List.of(boss));
	}

	@Test void errorsAre400Then401Then403Then404() {
		UUID x = employee("X6"), other = UUID.randomUUID();
		String url = "/api/graph/tenants/" + tenant + "/approvers?employeeId=";
		assertThat(rest.exchange(url + x + "&levels=0", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(login(false), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(url + other, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);   // nhân viên không tồn tại
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);       // chưa thuộc đơn vị nào
		UUID outsider = UUID.randomUUID(), foreign = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Khác')", foreign, "APR-F-" + foreign);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'FX', 'NV khác', ?, 'ACTIVE')", outsider, foreign, PAST);
		assertThat(rest.exchange(url + outsider, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN); // nhân viên tenant khác
	}

	@Test void p95UnderFiftyMillisecondsOnFiveThousandEmployeeTree() {
		// Đường đi thật gồm 5 cấp có trưởng là nhân viên thật; xung quanh là cây ma 781 đơn vị / 5.000 nhân viên chỉ có trong Neo4j.
		List<UUID> heads = new ArrayList<>();
		for (int i = 0; i < 5; i++) heads.add(employee("PH" + i));
		UUID parent = null, leaf = null;
		for (int i = 0; i < 5; i++) { parent = unit("P" + i, parent, heads.get(i)); if (i == 0) leaf = parent; }
		UUID x = employee("XP"); assign(x, parent, PAST); awaitAssigned(x, parent);
		try (var session = neo4j.session()) {
			session.run("""
					MATCH (r:OrgUnit {tenantId: $t, id: $root})
					UNWIND range(1, 5) AS i CREATE (a:OrgUnit {tenantId: $t, id: randomUUID(), ghost: $t, at: 1}) CREATE (r)-[:PARENT_OF {at: 1}]->(a)
					WITH a UNWIND range(1, 5) AS j CREATE (b:OrgUnit {tenantId: $t, id: randomUUID(), ghost: $t, at: 1}) CREATE (a)-[:PARENT_OF {at: 1}]->(b)
					WITH b UNWIND range(1, 5) AS k CREATE (c:OrgUnit {tenantId: $t, id: randomUUID(), ghost: $t, at: 1}) CREATE (b)-[:PARENT_OF {at: 1}]->(c)
					WITH c UNWIND range(1, 5) AS l CREATE (d:OrgUnit {tenantId: $t, id: randomUUID(), ghost: $t, at: 1}) CREATE (c)-[:PARENT_OF {at: 1}]->(d)
					CREATE (m:Employee {tenantId: $t, id: randomUUID(), ghost: $t}) CREATE (m)-[:MANAGES {effectiveFrom: '2020-01-01', at: 1}]->(d)
					WITH d UNWIND range(1, 8) AS n CREATE (e:Employee {tenantId: $t, id: randomUUID(), ghost: $t}) CREATE (e)-[:ASSIGNED_TO {effectiveFrom: '2020-01-01', at: 1, assignmentId: 'g'}]->(d)
					""", Map.of("t", tenant.toString(), "root", leaf.toString())).consume();
		}
		try {
			assertThat(count("MATCH (e:Employee {ghost: $t}) RETURN count(e)", Map.of("t", tenant.toString()))).isGreaterThanOrEqualTo(5000);
			awaitChain(x, today, 3, List.of(heads.get(4), heads.get(3), heads.get(2)));
			for (int i = 0; i < 10; i++) chain(x, today, 5);                  // làm nóng
			List<Long> millis = new ArrayList<>();
			for (int i = 0; i < 60; i++) {
				long start = System.nanoTime(); chain(x, today, 5); millis.add((System.nanoTime() - start) / 1_000_000);
			}
			Collections.sort(millis);
			assertThat(millis.get((int) Math.ceil(millis.size() * 0.95) - 1)).as("p95 (ms) của chuỗi 5 cấp, mọi mẫu: %s", millis).isLessThanOrEqualTo(50);
		}
		finally {
			try (var session = neo4j.session()) { session.run("MATCH (n {ghost: $t}) DETACH DELETE n", Map.of("t", tenant.toString())).consume(); }
		}
	}
}
