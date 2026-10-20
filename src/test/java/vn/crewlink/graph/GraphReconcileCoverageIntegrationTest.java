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
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/** Đối soát công thức lương, ủy quyền, kỳ nghỉ và tính tách biệt giữa các công ty. Dữ liệu nạp thẳng vào Postgres (không qua event) khi cần chứng minh dựng lại. */
@SuppressWarnings("unchecked")
class GraphReconcileCoverageIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate PAST = LocalDate.of(2024, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	private UUID tenant;
	private String token;
	private LocalDate today;

	@BeforeEach void seed() {
		today = LocalDate.now();
		tenant = newTenant();
		for (String code : new String[] {"GRAPH_RECONCILE", "PAYROLL_CONFIGURE", "PAYROLL_READ"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : "payroll");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		token = loginFor(tenant);
	}
	private UUID newTenant() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", id, "RCV-" + id);
		return id;
	}
	private String loginFor(UUID forTenant) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, HR, forTenant, today.minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }
	private Map<String, Object> reconcile(UUID forTenant, String jwt) {
		var r = rest.exchange("/api/graph/reconcile" + (forTenant == null ? "" : "?tenantId=" + forTenant), HttpMethod.POST, auth(jwt, null), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.OK);
		return r.getBody();
	}
	private int drift(Map<String, Object> report) { return ((Number) report.get("driftBefore")).intValue(); }
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}
	private void neo(String cypher, Map<String, Object> params) { try (var session = neo4j.session()) { session.run(cypher, params).consume(); } }
	private UUID employee(UUID forTenant, String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, forTenant, code, PAST);
		return id;
	}
	private UUID userOf(UUID employee) {
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, 'x', ?, 'ACTIVE')", user, "08" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L)), employee);
		return user;
	}

	@Test void payrollComponentsFormulaVersionsAndDependenciesAreRebuiltFromPostgresAndPrunedWhenStale() {
		// Nạp thẳng Postgres: tong_b dùng tong_a (có hai phiên bản) và biến hệ thống luong_cb; không qua event nên đồ thị còn trống.
		UUID a = UUID.randomUUID(), b = UUID.randomUUID();
		jdbc.update("INSERT INTO payroll_components (id, tenant_id, code, name, kind, sort_order, created_at, updated_at) VALUES (?, ?, 'tong_a', 'Tổng A', 'EARNING', 1, now(), now())", a, tenant);
		jdbc.update("INSERT INTO payroll_components (id, tenant_id, code, name, kind, sort_order, created_at, updated_at) VALUES (?, ?, 'tong_b', 'Tổng B', 'EARNING', 2, now(), now())", b, tenant);
		jdbc.update("INSERT INTO payroll_component_versions (id, tenant_id, component_id, version, formula, effective_from, effective_to, created_at, updated_at) VALUES (?, ?, ?, 1, 'luong_cb', ?, ?, now(), now())", UUID.randomUUID(), tenant, a, PAST, LocalDate.of(2025, 1, 1));
		jdbc.update("INSERT INTO payroll_component_versions (id, tenant_id, component_id, version, formula, effective_from, created_at, updated_at) VALUES (?, ?, ?, 2, 'luong_cb + phu_cap', ?, now(), now())", UUID.randomUUID(), tenant, a, LocalDate.of(2025, 1, 1));
		jdbc.update("INSERT INTO payroll_component_versions (id, tenant_id, component_id, version, formula, effective_from, created_at, updated_at) VALUES (?, ?, ?, 1, 'tong_a * 2', ?, now(), now())", UUID.randomUUID(), tenant, b, PAST);
		assertThat(drift(reconcile(tenant, token))).isGreaterThanOrEqualTo(10);   // 2 PayComponent + 3 FormulaVersion + 3 OF + 2 Variable + 3 DEPENDS_ON
		Map<String, Object> p = Map.of("t", tenant.toString());
		assertThat(count("MATCH (c:PayComponent {tenantId: $t}) RETURN count(c)", p)).isEqualTo(2);
		assertThat(count("MATCH (v:FormulaVersion {tenantId: $t})-[:OF]->(:PayComponent) RETURN count(v)", p)).isEqualTo(3);
		assertThat(count("MATCH (:PayComponent {tenantId: $t, code: 'tong_b'})-[:DEPENDS_ON]->(:PayComponent {code: 'tong_a'}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(count("MATCH (:PayComponent {tenantId: $t, code: 'tong_a'})-[:DEPENDS_ON]->(v:Variable) RETURN count(v)", p)).isEqualTo(2);   // phiên bản MỚI NHẤT: luong_cb, phu_cap
		assertThat(drift(reconcile(tenant, token))).isZero();

		// Làm lệch: mất thành phần cùng phiên bản, dư một phiên bản và một biến không còn dùng, mất cạnh phụ thuộc.
		neo("MATCH (c:PayComponent {tenantId: $t, code: 'tong_b'}) DETACH DELETE c", p);
		neo("MATCH (v:FormulaVersion {tenantId: $t, version: 1})-[:OF]->(:PayComponent {code: 'tong_a'}) DETACH DELETE v", p);
		neo("CREATE (:FormulaVersion {tenantId: $t, id: randomUUID(), version: 9, at: 1}), (:Variable {tenantId: $t, id: 'bien_cu', code: 'bien_cu', at: 1})", p);
		neo("MATCH (a:PayComponent {tenantId: $t, code: 'tong_a'})-[r:DEPENDS_ON]->(v:Variable {id: 'phu_cap'}) DELETE r", p);
		assertThat(drift(reconcile(tenant, token))).isGreaterThanOrEqualTo(7);
		assertThat(count("MATCH (c:PayComponent {tenantId: $t}) RETURN count(c)", p)).isEqualTo(2);
		assertThat(count("MATCH (v:FormulaVersion {tenantId: $t, version: 9}) RETURN count(v)", p)).isZero();
		assertThat(count("MATCH (v:Variable {tenantId: $t, id: 'bien_cu'}) RETURN count(v)", p)).isZero();
		assertThat(count("MATCH (:PayComponent {tenantId: $t, code: 'tong_b'})-[:DEPENDS_ON]->(:PayComponent {code: 'tong_a'}) RETURN count(*)", p)).isEqualTo(1);
		assertThat(drift(reconcile(tenant, token))).isZero();
	}

	@Test void delegationsKeepRevocationStateAndLeavesAreRebuiltAndStaleOnesPruned() {
		UUID principal = employee(tenant, "DP"), delegate = employee(tenant, "DD"), second = employee(tenant, "DS"), noAccount = employee(tenant, "DN");
		UUID uPrincipal = userOf(principal), uDelegate = userOf(delegate), uSecond = userOf(second);
		UUID user3 = UUID.randomUUID();   // tài khoản không gắn nhân viên: ủy quyền của nó không có node để nối nên không được kỳ vọng
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, 'x', 'ACTIVE')", user3, "07" + (10000000L + Math.abs(user3.getLeastSignificantBits() % 90000000L)));
		UUID active = UUID.randomUUID(), revoked = UUID.randomUUID(), orphan = UUID.randomUUID();
		jdbc.update("INSERT INTO approval_delegations (id, tenant_id, principal_user_id, delegate_user_id, effective_from, effective_to) VALUES (?, ?, ?, ?, ?, ?)", active, tenant, uPrincipal, uDelegate, today, today.plusDays(10));
		jdbc.update("INSERT INTO approval_delegations (id, tenant_id, principal_user_id, delegate_user_id, effective_from, effective_to, revoked_at) VALUES (?, ?, ?, ?, ?, ?, now())", revoked, tenant, uSecond, uDelegate, today, today.plusDays(10));
		jdbc.update("INSERT INTO approval_delegations (id, tenant_id, principal_user_id, delegate_user_id, effective_from) VALUES (?, ?, ?, ?, ?)", orphan, tenant, uPrincipal, user3, today.plusDays(20));
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, reason, status) VALUES (?, ?, ?, 'ANNUAL', ?, ?, 'phép', 'APPROVED')", UUID.randomUUID(), tenant, principal, today, today.plusDays(2));
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, reason, status) VALUES (?, ?, ?, 'UNPAID', ?, ?, 'từ chối', 'REJECTED')", UUID.randomUUID(), tenant, second, today, today);
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, requested_minutes, reason, status) VALUES (?, ?, ?, 'OVERTIME', ?, ?, 60, 'OT không phải nghỉ', 'APPROVED')", UUID.randomUUID(), tenant, noAccount, today, today);
		assertThat(drift(reconcile(tenant, token))).isGreaterThanOrEqualTo(3);
		Map<String, Object> p = Map.of("t", tenant.toString(), "a", active.toString(), "r", revoked.toString(), "o", orphan.toString());
		assertThat(count("MATCH (:Employee {tenantId: $t})-[x:DELEGATES_TO {delegationId: $a}]->(:Employee) WHERE x.active = true RETURN count(x)", p)).isEqualTo(1);
		assertThat(count("MATCH (:Employee {tenantId: $t})-[x:DELEGATES_TO {delegationId: $r}]->(:Employee) WHERE x.active = false RETURN count(x)", p)).isEqualTo(1);   // thu hồi vẫn là cạnh active=false
		assertThat(count("MATCH ()-[x:DELEGATES_TO {delegationId: $o}]->() RETURN count(x)", p)).isZero();
		assertThat(count("MATCH (:Employee {tenantId: $t})-[x:ON_LEAVE {active: true}]->(:LeavePeriod) RETURN count(x)", p)).isEqualTo(1);   // chỉ loại nghỉ cả ngày đã duyệt
		assertThat(drift(reconcile(tenant, token))).isZero();

		neo("MATCH (:Employee {tenantId: $t})-[x:DELEGATES_TO {delegationId: $a}]->() DELETE x", p);                                              // mất cạnh
		neo("MATCH (e:Employee {tenantId: $t, id: $emp}) MATCH (d:Employee {tenantId: $t, id: $del}) CREATE (e)-[:DELEGATES_TO {delegationId: 'ma', active: true, at: 1}]->(d)",
				Map.of("t", tenant.toString(), "emp", second.toString(), "del", delegate.toString()));                                              // dư cạnh không còn trong Postgres
		neo("MATCH (e:Employee {tenantId: $t, id: $emp}) CREATE (e)-[:ON_LEAVE {active: true, at: 1}]->(:LeavePeriod {tenantId: $t, id: 'ANNUAL|2020-01-01|2020-01-02', kind: 'ANNUAL', from: '2020-01-01', to: '2020-01-02'})",
				Map.of("t", tenant.toString(), "emp", delegate.toString()));                                                                           // dư kỳ nghỉ
		assertThat(drift(reconcile(tenant, token))).isGreaterThanOrEqualTo(3);
		assertThat(count("MATCH (:Employee {tenantId: $t})-[x:DELEGATES_TO {delegationId: $a}]->(:Employee) WHERE x.active = true RETURN count(x)", p)).isEqualTo(1);
		assertThat(count("MATCH ()-[x:DELEGATES_TO {delegationId: 'ma'}]->() RETURN count(x)", p)).isZero();
		assertThat(count("MATCH (p:LeavePeriod {tenantId: $t, id: 'ANNUAL|2020-01-01|2020-01-02'}) RETURN count(p)", p)).isZero();          // kỳ nghỉ mồ côi bị dọn
		assertThat(drift(reconcile(tenant, token))).isZero();
	}

	@Test void reconcilingOneCompanyNeverTouchesAnotherAndAllCompaniesRunInSequence() {
		UUID other = newTenant();
		String otherToken = loginFor(other);
		UUID skillA = UUID.randomUUID(), skillB = UUID.randomUUID();
		jdbc.update("INSERT INTO roster_skills (id, tenant_id, code, name, created_at, updated_at) VALUES (?, ?, 'SK', 'Kỹ năng', now(), now())", skillA, tenant);
		jdbc.update("INSERT INTO roster_skills (id, tenant_id, code, name, created_at, updated_at) VALUES (?, ?, 'SK', 'Kỹ năng', now(), now())", skillB, other);
		var reportA = reconcile(tenant, token);
		assertThat(reportA).containsEntry("tenantId", tenant.toString());
		assertThat(count("MATCH (s:Skill {id: $s}) RETURN count(s)", Map.of("s", skillA.toString()))).isEqualTo(1);
		assertThat(count("MATCH (s:Skill {id: $s}) RETURN count(s)", Map.of("s", skillB.toString()))).isZero();          // công ty kia chưa bị đụng tới
		assertThat(rest.exchange("/api/graph/reconcile?tenantId=" + other, HttpMethod.POST, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);   // không đối soát hộ công ty khác
		reconcile(other, otherToken);
		assertThat(count("MATCH (s:Skill {id: $s}) RETURN count(s)", Map.of("s", skillB.toString()))).isEqualTo(1);
		neo("MATCH (s:Skill {id: $s}) DETACH DELETE s", Map.of("s", skillA.toString()));
		neo("MATCH (s:Skill {id: $s}) DETACH DELETE s", Map.of("s", skillB.toString()));
		var all = reconcile(null, token);                                                                                 // mọi công ty, tuần tự
		List<Map<String, Object>> perTenant = (List<Map<String, Object>>) all.get("tenants");
		assertThat(perTenant.stream().map(t -> t.get("tenantId")).toList()).contains(tenant.toString(), other.toString());
		assertThat(count("MATCH (s:Skill) WHERE s.id IN [$a, $b] RETURN count(s)", Map.of("a", skillA.toString(), "b", skillB.toString()))).isEqualTo(2);
		assertThat(drift(reconcile(tenant, token))).isZero();
		assertThat(rest.exchange("/api/graph/reconcile", HttpMethod.POST, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
