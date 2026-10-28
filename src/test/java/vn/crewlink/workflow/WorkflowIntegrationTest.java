package vn.crewlink.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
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
import vn.crewlink.support.AbstractIntegrationTest;

class WorkflowIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired org.neo4j.driver.Driver neo4j;
	private UUID tenantId;
	private UUID requester, first, second, delegate;
	private String requesterToken, firstToken, secondToken, delegateToken;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "WF-" + tenantId, "Công ty");
		for (String code : List.of(WorkflowPermissions.WORKFLOW_CONFIGURE, WorkflowPermissions.WORKFLOW_SUBMIT,
				WorkflowPermissions.WORKFLOW_APPROVE, WorkflowPermissions.WORKFLOW_READ, WorkflowPermissions.WORKFLOW_DELEGATE)) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'workflow') ON CONFLICT (code) DO NOTHING",
				UUID.randomUUID(), code, code);
			UUID permissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permissionId);
			if (code.equals(WorkflowPermissions.WORKFLOW_READ) || code.equals(WorkflowPermissions.WORKFLOW_SUBMIT))
				jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", EMPLOYEE, permissionId);
		}
		requester = createUser(HR, tenantId); first = createUser(HR, tenantId);
		second = createUser(HR, tenantId); delegate = createUser(HR, tenantId);
		requesterToken = login(requester); firstToken = login(first);
		secondToken = login(second); delegateToken = login(delegate);
	}
	private UUID createUser(UUID role, UUID scopeId) {
		UUID id = UUID.randomUUID(); String phone = "09" + Math.abs(id.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				id, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), id, role, scopeId, LocalDate.now().minusDays(1));
		return id;
	}
	private String login(UUID userId) {
		String phone = jdbc.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, userId);
		var result = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) result.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String token, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/workflow/tenants/" + tenantId; }
	private String flows() { return base() + "/flows"; }
	private String requests() { return base() + "/requests"; }
	private String delegations() { return base() + "/delegations"; }
	private UUID linkEmployee(UUID user, String code) {
		UUID employee = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				employee, tenantId, code, "Nhân viên " + code, LocalDate.of(2020, 1, 1));
		jdbc.update("UPDATE users SET employee_id = ? WHERE id = ?", employee, user);
		return employee;
	}
	private Boolean delegationActive(String delegationId, UUID principal, UUID delegate) {
		try (var session = neo4j.session()) {
			var rows = session.run("MATCH (a:Employee {tenantId: $t, id: $a})-[r:DELEGATES_TO {delegationId: $d}]->(b:Employee {tenantId: $t, id: $b}) RETURN r.active AS active",
					Map.of("t", tenantId.toString(), "a", principal.toString(), "b", delegate.toString(), "d", delegationId)).list();
			return rows.isEmpty() ? null : rows.getFirst().get("active").asBoolean();
		}
	}

	@Test
	void acceptsTenantCodeInWorkflowUrls() {
		var response = rest.exchange("/api/workflow/tenants/WF-" + tenantId + "/flows", HttpMethod.GET,
				auth(requesterToken, null), List.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
	}
	private String flow(List<UUID> approvers) {
		var response = rest.postForEntity(flows(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "approverUserIds", approvers)), Map.class);
		assertThat(response.getStatusCode()).as("response: %s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) response.getBody().get("id");
	}
	private void activate(String id, LocalDate date) {
		var response = rest.exchange(flows() + "/" + id + "/activate", HttpMethod.PUT,
				auth(requesterToken, Map.of("effectiveFrom", date.toString())), Map.class);
		assertThat(response.getStatusCode()).as("response: %s", response.getBody()).isEqualTo(HttpStatus.OK);
	}
	private String submit() {
		var response = rest.postForEntity(requests(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).as("response: %s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) response.getBody().get("id");
	}
	private Map<String, Object> decide(String id, String token, String value, String comment) {
		var response = rest.postForEntity(requests() + "/" + id + "/decisions",
				auth(token, Map.of("decision", value, "comment", comment)), Map.class);
		assertThat(response.getStatusCode()).as("response: %s", response.getBody()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	@Test
	void approvesSequentiallyAndPreservesDecisionHistory() {
		String flowId = flow(List.of(first, second)); activate(flowId, LocalDate.now());
		String requestId = submit();
		assertThat(rest.postForEntity(requests() + "/" + requestId + "/decisions",
				auth(secondToken, Map.of("decision", "APPROVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(decide(requestId, firstToken, "APPROVED", "Đã kiểm tra"))
				.containsEntry("status", "PENDING").containsEntry("currentStep", 2);
		assertThat(decide(requestId, secondToken, "APPROVED", "Đồng ý"))
				.containsEntry("status", "APPROVED");
		var history = rest.exchange(requests() + "/" + requestId + "/history", HttpMethod.GET,
				auth(requesterToken, null), List.class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map>) history.getBody()).hasSize(2)
				.extracting(row -> row.get("comment")).containsExactly("Đã kiểm tra", "Đồng ý");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_decisions WHERE request_id = ?", Integer.class,
				UUID.fromString(requestId))).isEqualTo(2);
		assertThat(rest.postForEntity(requests() + "/" + requestId + "/decisions",
				auth(secondToken, Map.of("decision", "APPROVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		String newFlow = flow(List.of(second)); activate(newFlow, LocalDate.now().plusDays(1));
		assertThat(jdbc.queryForObject("SELECT effective_to FROM approval_flows WHERE id = ?", LocalDate.class,
				UUID.fromString(flowId))).isEqualTo(LocalDate.now().plusDays(1));
		assertThat(rest.exchange(flows() + "/" + flowId, HttpMethod.GET,
				auth(requesterToken, null), Map.class).getBody()).containsEntry("status", "RETIRED");
	}

	@Test
	void delegationLetsNamedSubstituteApproveAndRecordsBothActors() {
		String flowId = flow(List.of(first)); activate(flowId, LocalDate.now());
		UUID principalEmployee = linkEmployee(first, "DLG1"), delegateEmployee = linkEmployee(delegate, "DLG2");
		Map<String, Object> delegation = new HashMap<>();
		delegation.put("delegateUserId", delegate); delegation.put("effectiveFrom", LocalDate.now().toString());
		delegation.put("effectiveTo", LocalDate.now().plusDays(2).toString()); delegation.put("reason", "Quản lý vắng mặt");
		var granted = rest.postForEntity(delegations(), auth(firstToken, delegation), Map.class);
		assertThat(granted.getStatusCode()).as("response: %s", granted.getBody()).isEqualTo(HttpStatus.CREATED);
		String delegationId = (String) granted.getBody().get("id");
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, delegate, "DELEGATION_GRANTED")).isEqualTo(1));
		// DelegationChanged → Neo4j: (:Employee)-[:DELEGATES_TO {delegationId}]->(:Employee), đang hiệu lực.
		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(20)).untilAsserted(() -> assertThat(delegationActive(delegationId, principalEmployee, delegateEmployee)).isEqualTo(Boolean.TRUE));
		String requestId = submit();
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, first, "TASK_ASSIGNED")).isGreaterThanOrEqualTo(1);
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, delegate, "TASK_ASSIGNED")).isGreaterThanOrEqualTo(1);
		});
		assertThat(decide(requestId, delegateToken, "APPROVED", "Duyệt thay"))
				.containsEntry("status", "APPROVED");
		Map<String, Object> audit = (Map<String, Object>) rest.exchange(requests() + "/" + requestId + "/history",
				HttpMethod.GET, auth(requesterToken, null), List.class).getBody().getFirst();
		assertThat(audit).containsEntry("approverUserId", first.toString())
				.containsEntry("actorUserId", delegate.toString()).containsEntry("delegationId", delegationId);
		assertThat(rest.exchange(delegations() + "/" + delegationId, HttpMethod.DELETE,
				auth(firstToken, null), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM approval_delegations WHERE id = ?",
				Boolean.class, UUID.fromString(delegationId))).isTrue();
		org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(20)).untilAsserted(() -> assertThat(delegationActive(delegationId, principalEmployee, delegateEmployee)).isEqualTo(Boolean.FALSE));
		String next = submit();
		assertThat(rest.postForEntity(requests() + "/" + next + "/decisions",
				auth(delegateToken, Map.of("decision", "APPROVED")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void rejectsSubmissionWhenRequesterIsTheFixedApprover() {
		activate(flow(List.of(requester)), LocalDate.now());
		var response = rest.postForEntity(requests(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_requests WHERE tenant_id = ?", Integer.class, tenantId)).isZero();
	}

	@Test
	void movesPendingRequestsToTheNewFlowVersionOnActivation() {
		String oldFlow = flow(List.of(first)); activate(oldFlow, LocalDate.now());
		jdbc.update("UPDATE approval_flows SET effective_from = ? WHERE id = ?", LocalDate.now().minusDays(1), UUID.fromString(oldFlow));
		String requestId = submit();
		String newFlow = flow(List.of(second)); activate(newFlow, LocalDate.now());
		assertThat(jdbc.queryForObject("SELECT flow_id FROM approval_requests WHERE id = ?", UUID.class, UUID.fromString(requestId)))
				.isEqualTo(UUID.fromString(newFlow));
		assertThat(rest.postForEntity(requests() + "/" + requestId + "/decisions",
				auth(firstToken, Map.of("decision", "APPROVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(decide(requestId, secondToken, "APPROVED", "OK")).containsEntry("status", "APPROVED");
	}

	@Test
	void rejectsInvalidFlowsAndUnauthorizedOrDuplicateRequests() {
		assertThat(rest.getForEntity(flows(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(flows(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "approverUserIds", List.of())), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(flows() + "/" + UUID.randomUUID(), HttpMethod.GET,
				auth(requesterToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.postForEntity(requests(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		String flowId = flow(List.of(first)); activate(flowId, LocalDate.now());
		UUID documentId = UUID.randomUUID();
		assertThat(rest.postForEntity(requests(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "documentId", documentId)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.postForEntity(requests(), auth(requesterToken,
				Map.of("documentType", "LEAVE_REQUEST", "documentId", documentId)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		UUID limited = createUser(EMPLOYEE, tenantId); String limitedToken = login(limited);
		assertThat(rest.postForEntity(flows(), auth(limitedToken,
				Map.of("documentType", "OTHER", "approverUserIds", List.of(first))), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(flows(), HttpMethod.GET, auth(firstToken, null), List.class).getStatusCode())
				.isEqualTo(HttpStatus.OK);
		UUID outsideTenant = UUID.randomUUID();
		assertThat(rest.exchange("/api/workflow/tenants/" + outsideTenant + "/flows", HttpMethod.GET,
				auth(requesterToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}
}
