package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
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
import vn.crewlink.roster.SkillChanged;
import vn.crewlink.support.AbstractIntegrationTest;

/** Đối soát OrgUnit/WorkSite/Employee, FormulaChanged → PayComponent, và đo độ trễ đồng bộ từ outbox. */
class GraphSyncIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	private UUID tenant;
	private String token;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "SYN-" + tenant);
		for (String code : new String[] {"GRAPH_RECONCILE", "PAYROLL_CONFIGURE", "PAYROLL_READ"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "payroll");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private Map<?, ?> reconcile() {
		var response = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(null), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}

	@Test void reconciliationRebuildsOrganizationAndEmployeeGraphAndPrunesOrphans() {
		UUID root = UUID.randomUUID(), child = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID(), site = UUID.randomUUID(),
				boss = UUID.randomUUID(), worker = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'ROOT')", root, tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'CHILD')", child, tenant);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, NULL, 'Gốc', ?)", UUID.randomUUID(), root, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, 'Con', ?)", UUID.randomUUID(), child, root, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Kỹ sư', 5)", position, child, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'Công trình', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		for (UUID e : List.of(boss, worker))
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'Nhân viên', ?, 'ACTIVE')", e, tenant, "R" + e.toString().substring(0, 8), LocalDate.of(2020, 1, 1));
		jdbc.update("UPDATE org_unit_versions SET head_employee_id = ? WHERE org_unit_id = ?", boss, child);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, manager_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, ?, ?, 'PRIMARY', ?)",
				UUID.randomUUID(), worker, child, position, site, boss, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)",
				UUID.randomUUID(), boss, root, position, LocalDate.of(2024, 1, 1));

		// Dữ liệu nạp thẳng vào Postgres (không qua event) → Neo4j lệch; đối soát phải dựng lại đủ node và cạnh.
		assertThat(((Number) reconcile().get("driftBefore")).intValue()).isGreaterThanOrEqualTo(8);
		Map<String, Object> p = Map.of("t", tenant.toString(), "root", root.toString(), "child", child.toString(), "w", worker.toString(), "b", boss.toString(), "s", site.toString());
		assertThat(count("MATCH (:OrgUnit {tenantId: $t, id: $root})-[:PARENT_OF]->(:OrgUnit {tenantId: $t, id: $child}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {tenantId: $t, id: $w})-[:ASSIGNED_TO]->(:OrgUnit {id: $child}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {id: $w})-[:WORKS_AT]->(:WorkSite {tenantId: $t, id: $s}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {id: $w})-[:REPORTS_TO]->(:Employee {tenantId: $t, id: $b}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {tenantId: $t, id: $b})-[:MANAGES]->(:OrgUnit {id: $child}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(((Number) reconcile().get("driftBefore")).intValue()).isZero();

		try (var session = neo4j.session()) { // làm lệch: mất node + cạnh, dư cạnh/node/nhân viên không có trong Postgres
			session.run("MATCH (o:OrgUnit {id: $child}) DETACH DELETE o", p).consume();
			session.run("MATCH (e:Employee {id: $w}) MATCH (x:WorkSite {id: $s}) CREATE (e)-[:REPORTS_TO {at: 1}]->(:Employee {tenantId: $t, id: randomUUID(), at: 1})", p).consume();
			session.run("CREATE (:OrgUnit {tenantId: $t, id: randomUUID(), at: 1})", p).consume();
		}
		assertThat(((Number) reconcile().get("driftBefore")).intValue()).isGreaterThanOrEqualTo(3);
		assertThat(count("MATCH (:OrgUnit {tenantId: $t, id: $root})-[:PARENT_OF]->(:OrgUnit {tenantId: $t, id: $child}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {id: $w})-[:ASSIGNED_TO]->(:OrgUnit {id: $child}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {id: $w})-[r:REPORTS_TO]->() RETURN count(r)", p)).isEqualTo(1);
		assertThat(count("MATCH (o:OrgUnit {tenantId: $t}) RETURN count(o)", p)).isEqualTo(2);
		assertThat(((Number) reconcile().get("driftBefore")).intValue()).isZero();
	}

	@Test void formulaVersionsProjectComponentsAndDependencyEdges() {
		String base = "/api/payroll/tenants/" + tenant + "/components";
		var luong = rest.postForEntity(base, auth(Map.of("code", "tong_a", "name", "Tổng A", "kind", "EARNING", "formula", "luong_cb", "effectiveFrom", "2026-01-01")), Map.class);
		assertThat(luong.getStatusCode()).as("%s", luong.getBody()).isEqualTo(HttpStatus.CREATED);
		var thue = rest.postForEntity(base, auth(Map.of("code", "tong_b", "name", "Tổng B", "kind", "EARNING", "formula", "tong_a * 2", "effectiveFrom", "2026-01-01")), Map.class);
		assertThat(thue.getStatusCode()).as("%s", thue.getBody()).isEqualTo(HttpStatus.CREATED);
		Map<String, Object> p = Map.of("t", tenant.toString());
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(count(
				"MATCH (b:PayComponent {tenantId: $t, code: 'tong_b'})-[:DEPENDS_ON]->(a:PayComponent {code: 'tong_a'}) RETURN count(*)", p)).isEqualTo(1));
		// Thêm phiên bản mới cho tong_a: phiên bản cũ đóng hiệu lực, đồ thị có 2 FormulaVersion, cạnh phụ thuộc không đổi.
		String id = (String) luong.getBody().get("id");
		var added = rest.postForEntity(base + "/" + id + "/versions", auth(Map.of("formula", "luong_cb + 1", "effectiveFrom", "2026-06-01")), Map.class);
		assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			assertThat(count("MATCH (v:FormulaVersion {tenantId: $t})-[:OF]->(:PayComponent {code: 'tong_a'}) RETURN count(v)", p)).isEqualTo(2);
			assertThat(count("MATCH (v:FormulaVersion {tenantId: $t, version: 1})-[:OF]->(:PayComponent {code: 'tong_a'}) WHERE v.effectiveTo = '2026-06-01' RETURN count(v)", p)).isEqualTo(1);
		});
		assertThat(count("MATCH (:PayComponent {tenantId: $t, code: 'tong_b'})-[r:DEPENDS_ON]->(:PayComponent {code: 'tong_a'}) RETURN count(r)", p)).isEqualTo(1);
		assertThat(count("MATCH (c:PayComponent {tenantId: $t, code: 'tong_a'}) WHERE c.version = 2 RETURN count(c)", p)).isEqualTo(1);
	}

	@Test void syncLatencyP95FromOutboxStaysUnderFiveSeconds() {
		for (int i = 0; i < 50; i++) {
			int n = i;
			transactions.executeWithoutResult(s -> publisher.publishEvent(new SkillChanged(tenant, UUID.randomUUID(), "LAT" + n, "Độ trễ " + n, Instant.now())));
		}
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (s:Skill {tenantId: $t}) RETURN count(s)", Map.of("t", tenant.toString()))).isEqualTo(50));
		var response = rest.exchange("/api/graph/sync-latency?minutes=10", HttpMethod.GET, auth(null), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		Map<?, ?> body = response.getBody();
		assertThat(((Number) body.get("completed")).longValue()).isGreaterThanOrEqualTo(50);
		assertThat(((Number) body.get("p95Seconds")).doubleValue()).as("p95 độ trễ đồng bộ (s)").isLessThanOrEqualTo(5.0);
		assertThat(rest.exchange("/api/graph/sync-latency?minutes=0", HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		String today = java.time.LocalDate.now().toString();
		var byDate = rest.exchange("/api/graph/sync-latency?from=" + today + "&to=" + today, HttpMethod.GET, auth(null), Map.class);
		assertThat(byDate.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(byDate.getBody().get("from")).isEqualTo(today);
		assertThat(((Number) byDate.getBody().get("completed")).longValue()).isGreaterThanOrEqualTo(50);
		assertThat(rest.exchange("/api/graph/sync-latency?from=" + today, HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/graph/sync-latency?from=" + today + "&to=2000-01-01", HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}
}
