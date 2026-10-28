package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Cây tổ chức theo hiệu lực trong đồ thị: mỗi phiên bản đơn vị một cạnh cha và một cạnh trưởng. Người duyệt, phạm vi dữ liệu và chính sách phải đúng cho
 * từng ngày trước/sau khi đổi cây và khớp Postgres (`OrganizationQuery.parentAt` / `PolicyQuery.resolve`).
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class OrgTreeHistoryIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate START = LocalDate.of(2020, 1, 1), REORG = LocalDate.of(2025, 6, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	@Autowired ScopeQuery scopeQuery;
	private UUID tenant, level;
	private String token;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); level = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "OTH-" + tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		for (String code : new String[] {"POLICY_READ", "POLICY_CONFIGURE", "GRAPH_POLICY_QUERY", "GRAPH_APPROVER_QUERY", "GRAPH_RECONCILE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "policy");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private UUID employee(String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, tenant, code, START);
		return id;
	}
	private UUID unit(String code) { UUID id = UUID.randomUUID(); jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", id, tenant, code); return id; }
	private void version(UUID unit, UUID parent, UUID head, LocalDate from, LocalDate to) {
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from, effective_to) VALUES (?, ?, ?, 'ĐV', ?, ?, ?)",
				UUID.randomUUID(), unit, parent, head, from, to);
	}
	private void assign(UUID employee, UUID unit) {
		UUID position = UUID.randomUUID();
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Vị trí', 50)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, START);
	}
	private void reconcile() {
		var r = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), Map.class);
		assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
	}
	private int reconcileDrift() {
		var r = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), Map.class);
		assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
		return ((Number) r.getBody().get("driftBefore")).intValue();
	}
	private List<String> approvers(UUID employee, LocalDate date) {
		var r = rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + employee + "&date=" + date + "&levels=5", HttpMethod.GET, auth(null), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.OK);
		return ((List<Map<String, Object>>) r.getBody().get("approvers")).stream().map(a -> (String) a.get("approverEmployeeId")).toList();
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}
	private void neo(String cypher, Map<String, Object> params) { try (var session = neo4j.session()) { session.run(cypher, params).consume(); } }
	private Set<UUID> scope(UUID manager, LocalDate from, LocalDate to) { return scopeQuery.employeesManagedBy(tenant, manager, from, to); }
	private void publish(Object event) { transactions.executeWithoutResult(s -> publisher.publishEvent(event)); }

	@Test void apiAnswersCorrectlyOnEitherSideOfAReorganizationAndMatchesPostgres() {
		UUID hA = employee("HA"), hB = employee("HB"), x = employee("X");
		UUID rootA = unit("A"), rootB = unit("B"), team = unit("TEAM");
		version(rootA, null, hA, START, null); version(rootB, null, hB, START, null);
		version(team, rootA, null, START, REORG);          // TEAM thuộc A đến hết 31/05/2025
		version(team, rootB, null, REORG, null);           // rồi thuộc B từ 01/06/2025
		assign(x, team);
		UUID pA = policy("OVERTIME", "Chính sách A", "ORG_UNIT", rootA), pB = policy("OVERTIME", "Chính sách B", "ORG_UNIT", rootB);
		reconcile();                                       // dựng toàn bộ lịch sử phiên bản vào đồ thị
		LocalDate before = LocalDate.of(2025, 1, 1), after = LocalDate.of(2025, 7, 1);

		assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) RETURN count(r)", Map.of("t", team.toString()))).isEqualTo(2);   // mỗi phiên bản một cạnh, cạnh cũ được đóng chứ không xóa
		assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) WHERE r.effectiveTo = $d RETURN count(r)", Map.of("t", team.toString(), "d", REORG.toString()))).isEqualTo(1);
		// Người duyệt: cây của đúng ngày.
		assertThat(approvers(x, before)).containsExactly(hA.toString());
		assertThat(approvers(x, after)).containsExactly(hB.toString());
		// Chính sách: đồ thị khớp bộ phân giải Postgres ở cả hai ngày và chọn đúng chính sách theo cây của ngày đó.
		for (LocalDate d : List.of(before, REORG.minusDays(1), REORG, after)) assertThat(viaGraph(x, d).getBody()).as("ngày %s", d).isEqualTo(reference(x, d).getBody());
		assertThat(viaGraph(x, before).getBody()).containsEntry("policyId", pA.toString());
		assertThat(viaGraph(x, after).getBody()).containsEntry("policyId", pB.toString());
		// Phạm vi: chỉ nhân viên của đơn vị trong khoảng cây còn cha đó; khoảng cắt ngang ngày đổi cây thì cả hai thấy.
		assertThat(scope(hA, before, before.plusDays(30))).containsExactly(x);
		assertThat(scope(hA, after, after.plusDays(30))).isEmpty();
		assertThat(scope(hB, before, before.plusDays(30))).isEmpty();
		assertThat(scope(hB, after, after.plusDays(30))).containsExactly(x);
		assertThat(scope(hA, REORG.minusDays(10), REORG.plusDays(10))).containsExactly(x);
		assertThat(scope(hB, REORG.minusDays(10), REORG.plusDays(10))).containsExactly(x);
		assertThat(scope(hA, REORG, REORG.plusDays(10))).isEmpty();                      // ngày đầu của phiên bản mới: không còn thuộc A

		// Đối soát: sạch, rồi tự sửa khi mất cạnh lịch sử hoặc dư cạnh không có trong Postgres.
		assertThat(reconcileDrift()).isZero();
		neo("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) WHERE r.effectiveTo IS NOT NULL DELETE r", Map.of("t", team.toString()));
		neo("MATCH (a:OrgUnit {id: $a}), (t:OrgUnit {id: $t}) CREATE (a)-[:PARENT_OF {versionId: 'ghost', effectiveFrom: '2001-01-01', at: 1}]->(t)", Map.of("a", rootB.toString(), "t", team.toString()));
		assertThat(reconcileDrift()).isGreaterThanOrEqualTo(2);
		assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) RETURN count(r)", Map.of("t", team.toString()))).isEqualTo(2);
		assertThat(count("MATCH ()-[r:PARENT_OF {versionId: 'ghost'}]->() RETURN count(r)", Map.of())).isZero();
		assertThat(approvers(x, before)).containsExactly(hA.toString());
		assertThat(reconcileDrift()).isZero();
	}

	@Test void aPersonWhoHeadsAUnitInTwoSeparatePeriodsIsNotMergedIntoOneContinuousWindow() {
		UUID p = employee("P"), h2 = employee("H2"), y = employee("Y");
		UUID u = unit("U");
		version(u, null, p, START, LocalDate.of(2022, 1, 1));
		version(u, null, h2, LocalDate.of(2022, 1, 1), LocalDate.of(2024, 1, 1));
		version(u, null, p, LocalDate.of(2024, 1, 1), null);
		assign(y, u);
		reconcile();
		assertThat(count("MATCH (:Employee {id: $p})-[r:MANAGES]->(:OrgUnit {id: $u}) RETURN count(r)", Map.of("p", p.toString(), "u", u.toString()))).isEqualTo(2);   // hai giai đoạn = hai cạnh
		assertThat(scope(p, LocalDate.of(2021, 1, 1), LocalDate.of(2021, 12, 31))).containsExactly(y);
		assertThat(scope(p, LocalDate.of(2023, 1, 1), LocalDate.of(2023, 12, 31))).isEmpty();      // giai đoạn H2 làm trưởng
		assertThat(scope(p, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))).containsExactly(y);
		assertThat(scope(p, LocalDate.of(2021, 12, 1), LocalDate.of(2022, 2, 1))).containsExactly(y);   // khoảng cắt giai đoạn đầu của P (hết 31/12/2021)
		assertThat(scope(p, LocalDate.of(2022, 2, 1), LocalDate.of(2023, 1, 31))).isEmpty();          // toàn bộ khoảng nằm trong giai đoạn của H2
		assertThat(scope(p, LocalDate.of(2023, 12, 1), LocalDate.of(2024, 2, 1))).containsExactly(y);  // khoảng cắt đầu giai đoạn thứ hai của P (từ 01/01/2024)
		assertThat(scope(h2, LocalDate.of(2023, 1, 1), LocalDate.of(2023, 12, 31))).containsExactly(y);
		assertThat(scope(h2, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))).isEmpty();
		assertThat(approvers(y, LocalDate.of(2023, 6, 1))).containsExactly(h2.toString());
		assertThat(approvers(y, LocalDate.of(2025, 6, 1))).containsExactly(p.toString());
		assertThat(reconcileDrift()).isZero();
	}

	@Test void eventsArrivingOutOfOrderAndAVersionWithoutParentStillCloseTheEdgesCorrectly() {
		UUID a = UUID.randomUUID(), b = UUID.randomUUID(), team = UUID.randomUUID(), v1 = UUID.randomUUID(), v2 = UUID.randomUUID(), v3 = UUID.randomUUID();
		Instant t0 = Instant.now().minusSeconds(60);
		LocalDate rootFrom = LocalDate.of(2026, 1, 1);
		publish(new OrgUnitChanged(a, tenant, "A", UUID.randomUUID(), null, "A", null, START, null, t0));
		publish(new OrgUnitChanged(b, tenant, "B", UUID.randomUUID(), null, "B", null, START, null, t0));
		// Phiên bản MỚI (đổi sang B) được xử lý trước phiên bản CŨ (thuộc A): cạnh cũ vẫn phải bị đóng đúng ngày.
		publish(new OrgUnitChanged(team, tenant, "TEAM", v2, b, "TEAM", null, REORG, null, t0.plusSeconds(2)));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF {versionId: $v}]->(:OrgUnit {id: $t}) RETURN count(r)", Map.of("v", v2.toString(), "t", team.toString()))).isEqualTo(1));
		publish(new OrgUnitChanged(team, tenant, "TEAM", v1, a, "TEAM", null, START, null, t0.plusSeconds(1)));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF {versionId: $v}]->(:OrgUnit {id: $t}) WHERE r.effectiveTo = $d RETURN count(r)",
				Map.of("v", v1.toString(), "t", team.toString(), "d", REORG.toString()))).isEqualTo(1));
		// Phiên bản không có cha (đơn vị trở thành gốc) đóng cạnh cha đang mở từ ngày của nó, không xóa.
		publish(new OrgUnitChanged(team, tenant, "TEAM", v3, null, "TEAM", null, rootFrom, null, t0.plusSeconds(3)));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF {versionId: $v}]->(:OrgUnit {id: $t}) WHERE r.effectiveTo = $d RETURN count(r)",
				Map.of("v", v2.toString(), "t", team.toString(), "d", rootFrom.toString()))).isEqualTo(1));
		assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) RETURN count(r)", Map.of("t", team.toString()))).isEqualTo(2);
		assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) WHERE r.effectiveTo IS NULL RETURN count(r)", Map.of("t", team.toString()))).isZero();
		// Phát lại cùng một event không tạo cạnh trùng.
		publish(new OrgUnitChanged(team, tenant, "TEAM", v2, b, "TEAM", null, REORG, null, t0.plusSeconds(2)));
		await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(8)).untilAsserted(() -> assertThat(count("MATCH (:OrgUnit)-[r:PARENT_OF]->(:OrgUnit {id: $t}) RETURN count(r)", Map.of("t", team.toString()))).isEqualTo(2));
	}

	private UUID policy(String type, String name, String targetType, UUID target) {
		var created = rest.postForEntity("/api/policy/tenants/" + tenant + "/policies", auth(Map.of("type", type, "name", name, "value", Map.of(vn.crewlink.policy.PolicyTypes.VALUE_KEYS.get(type).iterator().next(), 1))), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID id = UUID.fromString((String) created.getBody().get("id"));
		var assigned = rest.postForEntity("/api/policy/tenants/" + tenant + "/policies/" + id + "/assignments", auth(Map.of("targetType", targetType, "targetId", target, "effectiveFrom", START.toString())), Map.class);
		assertThat(assigned.getStatusCode()).as("%s", assigned.getBody()).isEqualTo(HttpStatus.CREATED);
		return id;
	}
	private ResponseEntity<Map> reference(UUID employee, LocalDate date) {
		return rest.exchange("/api/policy/tenants/" + tenant + "/resolve?employeeId=" + employee + "&type=OVERTIME&date=" + date, HttpMethod.GET, auth(null), Map.class);
	}
	private ResponseEntity<Map> viaGraph(UUID employee, LocalDate date) {
		return rest.exchange("/api/graph/tenants/" + tenant + "/policies/resolve?employeeId=" + employee + "&type=OVERTIME&date=" + date, HttpMethod.GET, auth(null), Map.class);
	}
}
