package vn.crewlink.workflow.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import vn.crewlink.workflow.ApproverResolver;
import vn.crewlink.workflow.WorkflowPermissions;

/**
 * Luồng duyệt theo cây tổ chức đi hết đường: cấu hình luồng → nộp đơn → graph (Neo4j, dựng bằng domain event) chốt người duyệt
 * từng cấp → duyệt nhiều cấp, trưởng nghỉ → người được ủy quyền, leo thang sau khi quá hạn.
 */
class OrgTreeWorkflowIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	@Autowired ApproverResolver resolver;
	@Autowired ApprovalEscalationService escalation;
	private UUID tenant, root, team;
	private LocalDate today;
	private Person requester, head, boss, delegate;

	private record Person(UUID employee, UUID user, String token) {}

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); today = LocalDate.now();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "OT-" + tenant);
		for (String code : List.of(WorkflowPermissions.WORKFLOW_CONFIGURE, WorkflowPermissions.WORKFLOW_SUBMIT,
				WorkflowPermissions.WORKFLOW_APPROVE, WorkflowPermissions.WORKFLOW_READ, WorkflowPermissions.WORKFLOW_DELEGATE)) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'workflow') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		requester = person("RQ"); head = person("HD"); boss = person("BS"); delegate = person("DG");
		root = unit("ROOT", null, boss.employee());
		team = unit("TEAM", root, head.employee());
		assign(requester.employee(), team);
		awaitChain(List.of(head.employee(), boss.employee()));
	}

	private Person person(String code) {
		UUID employee = UUID.randomUUID(), user = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')", employee, tenant, code, "NV " + code, PAST);
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, today.minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		return new Person(employee, user, (String) login.getBody().get("accessToken"));
	}
	private void publish(Object event) { transactions.executeWithoutResult(s -> publisher.publishEvent(event)); }
	private UUID unit(String code, UUID parent, UUID head) {
		UUID id = UUID.randomUUID();
		publish(new OrgUnitChanged(id, tenant, code, UUID.randomUUID(), parent, "Đơn vị " + code, head, PAST, null, Instant.now()));
		return id;
	}
	private void assign(UUID employee, UUID unit) {
		publish(new EmployeeAssignmentChanged(UUID.randomUUID(), tenant, employee, unit, null, null, null, "PRIMARY", PAST, null, Instant.now()));
	}
	private List<UUID> chain() { return resolver.resolve(tenant, requester.employee(), today, 5).stream().map(ApproverResolver.ResolvedApprover::approverEmployeeId).toList(); }
	private void awaitChain(List<UUID> expected) {
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(chain()).containsExactlyElementsOf(expected));
	}

	private <T> HttpEntity<T> auth(Person p, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(p.token()); return new HttpEntity<>(body, h); }
	private String base() { return "/api/workflow/tenants/" + tenant; }
	private String orgTreeFlow(Map<String, Object> extra) {
		Map<String, Object> body = new HashMap<>(Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE", "orgLevels", 2));
		body.putAll(extra);
		var created = rest.postForEntity(base() + "/flows", auth(boss, body), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		String id = (String) created.getBody().get("id");
		var activated = rest.exchange(base() + "/flows/" + id + "/activate", HttpMethod.PUT, auth(boss, Map.of("effectiveFrom", today.toString())), Map.class);
		assertThat(activated.getStatusCode()).as("%s", activated.getBody()).isEqualTo(HttpStatus.OK);
		return id;
	}
	@SuppressWarnings("unchecked")
	private Map<String, Object> submit() {
		var response = rest.postForEntity(base() + "/requests", auth(requester, Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return response.getBody();
	}
	private ResponseSpec decide(String request, Person who, String value) {
		var response = rest.postForEntity(base() + "/requests/" + request + "/decisions", auth(who, Map.of("decision", value, "comment", "ok")), Map.class);
		return new ResponseSpec(response.getStatusCode(), response.getBody());
	}
	private record ResponseSpec(HttpStatus status, Map<String, Object> body) {
		ResponseSpec(org.springframework.http.HttpStatusCode code, Map<String, Object> body) { this(HttpStatus.valueOf(code.value()), body); }
	}
	@SuppressWarnings("unchecked")
	private Map<String, Object> chainOf(String request) {
		return rest.exchange(base() + "/requests/" + request + "/chain", HttpMethod.GET, auth(requester, null), Map.class).getBody();
	}

	@Test void leaveGoesThroughEveryLevelOfTheOrgTreeInOrder() {
		orgTreeFlow(Map.of());
		Map<String, Object> request = submit();
		String id = (String) request.get("id");
		assertThat(request).containsEntry("approverSource", "ORG_TREE").containsEntry("currentApproverUserId", head.user().toString());
		@SuppressWarnings("unchecked") List<Map<String, Object>> steps = (List<Map<String, Object>>) chainOf(id).get("steps");
		assertThat(steps).extracting(s -> s.get("assigneeUserId")).containsExactly(head.user().toString(), boss.user().toString());
		assertThat(decide(id, boss, "APPROVED").status()).isEqualTo(HttpStatus.FORBIDDEN);          // chưa đến cấp 2
		assertThat(decide(id, requester, "APPROVED").status()).isEqualTo(HttpStatus.FORBIDDEN);     // không tự duyệt
		assertThat(decide(id, head, "APPROVED").body()).containsEntry("status", "PENDING").containsEntry("currentStep", 2)
				.containsEntry("currentApproverUserId", boss.user().toString());
		assertThat(decide(id, boss, "APPROVED").body()).containsEntry("status", "APPROVED");
	}

	@Test void managerOnLeaveHandsOffToDelegateAndHistoryNamesBoth() {
		orgTreeFlow(Map.of());
		var granted = rest.postForEntity(base() + "/delegations", auth(head, Map.of("delegateUserId", delegate.user(),
				"effectiveFrom", today.toString(), "effectiveTo", today.plusDays(3).toString(), "reason", "Đi công tác")), Map.class);
		assertThat(granted.getStatusCode()).as("%s", granted.getBody()).isEqualTo(HttpStatus.CREATED);
		String delegationId = (String) granted.getBody().get("id");
		publish(new LeaveDecided(tenant, head.employee(), LeaveKinds.ANNUAL, today, today.plusDays(2), "APPROVED", Instant.now()));
		awaitChain(List.of(delegate.employee(), boss.employee()));
		Map<String, Object> request = submit();
		String id = (String) request.get("id");
		assertThat(request).containsEntry("currentApproverUserId", delegate.user().toString());
		@SuppressWarnings("unchecked") Map<String, Object> first = ((List<Map<String, Object>>) chainOf(id).get("steps")).getFirst();
		assertThat(first).containsEntry("approverUserId", head.user().toString()).containsEntry("assigneeUserId", delegate.user().toString())
				.containsEntry("delegationId", delegationId);
		assertThat(decide(id, delegate, "APPROVED").body()).containsEntry("currentStep", 2);
		@SuppressWarnings("unchecked") Map<String, Object> audit = (Map<String, Object>) rest.exchange(base() + "/requests/" + id + "/history",
				HttpMethod.GET, auth(requester, null), List.class).getBody().getFirst();
		assertThat(audit).containsEntry("approverUserId", head.user().toString()).containsEntry("actorUserId", delegate.user().toString())
				.containsEntry("delegationId", delegationId);
	}

	@Test void overdueStepEscalatesToNextLevelAfterTheConfiguredHours() {
		orgTreeFlow(Map.of("escalateAfterHours", 24));
		String id = (String) submit().get("id");
		assertThat(escalation.escalateOverdue(Instant.now())).isZero();                           // chưa quá hạn
		jdbc.update("UPDATE approval_request_steps SET assigned_at = now() - interval '25 hours' WHERE request_id = ? AND step_order = 1", UUID.fromString(id));
		assertThat(escalation.escalateOverdue(Instant.now())).isEqualTo(1);
		assertThat(escalation.escalateOverdue(Instant.now())).isZero();                           // không leo thang lại
		Map<String, Object> request = rest.exchange(base() + "/requests/" + id, HttpMethod.GET, auth(requester, null), Map.class).getBody();
		assertThat(request).containsEntry("currentStep", 2).containsEntry("currentApproverUserId", boss.user().toString());
		@SuppressWarnings("unchecked") List<Map<String, Object>> escalations = (List<Map<String, Object>>) chainOf(id).get("escalations");
		assertThat(escalations).hasSize(1);
		assertThat(escalations.getFirst()).containsEntry("fromAssigneeUserId", head.user().toString()).containsEntry("toAssigneeUserId", boss.user().toString());
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = 'APPROVAL_ESCALATED'", Integer.class, requester.user())).isEqualTo(1));
		assertThat(decide(id, head, "APPROVED").status()).isEqualTo(HttpStatus.FORBIDDEN);          // cấp 1 mất quyền sau khi bị leo thang
		assertThat(decide(id, boss, "APPROVED").body()).containsEntry("status", "APPROVED");
		// Cấp cuối quá hạn: không còn cấp để leo, chỉ đánh dấu để không quét lại.
		String last = (String) submit().get("id");
		jdbc.update("UPDATE approval_request_steps SET assigned_at = now() - interval '25 hours' WHERE request_id = ? AND step_order = 1", UUID.fromString(last));
		assertThat(escalation.escalateOverdue(Instant.now())).isEqualTo(1);
		jdbc.update("UPDATE approval_request_steps SET assigned_at = now() - interval '25 hours' WHERE request_id = ? AND step_order = 2", UUID.fromString(last));
		assertThat(escalation.escalateOverdue(Instant.now())).isZero();
		assertThat(jdbc.queryForObject("SELECT escalated_at IS NOT NULL FROM approval_request_steps WHERE request_id = ? AND step_order = 2", Boolean.class, UUID.fromString(last))).isTrue();
		assertThat(jdbc.queryForObject("SELECT current_step FROM approval_requests WHERE id = ?", Integer.class, UUID.fromString(last))).isEqualTo(2);
	}

	@Test void fixedFlowsAreNeverEscalated() {
		var created = rest.postForEntity(base() + "/flows", auth(boss, Map.of("documentType", "LEAVE_REQUEST", "approverUserIds", List.of(head.user(), boss.user()))), Map.class);
		String flow = (String) created.getBody().get("id");
		rest.exchange(base() + "/flows/" + flow + "/activate", HttpMethod.PUT, auth(boss, Map.of("effectiveFrom", today.toString())), Map.class);
		String id = (String) submit().get("id");
		assertThat(jdbc.queryForObject("SELECT approver_source FROM approval_requests WHERE id = ?", String.class, UUID.fromString(id))).isEqualTo("FIXED");
		escalation.escalateOverdue(Instant.now().plus(Duration.ofDays(30)));                       // dù quá hạn bao lâu, luồng cố định không leo thang
		assertThat(jdbc.queryForObject("SELECT current_step FROM approval_requests WHERE id = ?", Integer.class, UUID.fromString(id))).isEqualTo(1);
	}

	@Test void invalidOrgTreeConfigurationIsRejected() {
		String flows = base() + "/flows";
		assertThat(rest.postForEntity(flows, auth(boss, Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);                                                  // thiếu số cấp
		assertThat(rest.postForEntity(flows, auth(boss, Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE", "orgLevels", 2, "onGraphFailure", "FALLBACK")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);                                                  // FALLBACK mà không có người duyệt cố định
		assertThat(rest.postForEntity(flows, auth(boss, Map.of("documentType", "LEAVE_REQUEST", "approverUserIds", List.of(head.user()), "orgLevels", 2)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);                                                  // orgLevels chỉ dùng cho ORG_TREE
		assertThat(rest.postForEntity(flows, auth(boss, Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE", "orgLevels", 11)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test void requesterWithoutUnitCannotSubmitWhenGraphRejects() {
		orgTreeFlow(Map.of());
		Person stranger = person("ST");                                                              // chưa thuộc đơn vị nào
		var response = rest.postForEntity(base() + "/requests", auth(stranger, Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}
}
