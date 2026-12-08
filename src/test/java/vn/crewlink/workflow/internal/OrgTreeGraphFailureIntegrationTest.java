package vn.crewlink.workflow.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.crewlink.support.AbstractIntegrationTest;
import vn.crewlink.workflow.ApproverResolver;
import vn.crewlink.workflow.ApproverUnavailableException;
import vn.crewlink.workflow.WorkflowPermissions;

/** Không tra được chuỗi người duyệt: luồng FALLBACK quay về người duyệt cấu hình cứng và báo người nộp; luồng REJECT từ chối nộp đơn (503). */
class OrgTreeGraphFailureIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@MockitoBean ApproverResolver resolver;
	private UUID tenant, requester, fixed;
	private String requesterToken, fixedToken;
	private final LocalDate today = LocalDate.now();

	@BeforeEach void seed() {
		when(resolver.resolve(any(), any(), any(), anyInt())).thenThrow(new ApproverUnavailableException("Không tra được chuỗi người duyệt", null));
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "OF-" + tenant);
		for (String code : List.of(WorkflowPermissions.WORKFLOW_CONFIGURE, WorkflowPermissions.WORKFLOW_SUBMIT,
				WorkflowPermissions.WORKFLOW_APPROVE, WorkflowPermissions.WORKFLOW_READ, WorkflowPermissions.WORKFLOW_DELEGATE)) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'workflow') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		requester = user(); fixed = user();
		requesterToken = login(requester); fixedToken = login(fixed);
		UUID employee = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'RQ', 'NV', ?, 'ACTIVE')", employee, tenant, today.minusYears(1));
		jdbc.update("UPDATE users SET employee_id = ? WHERE id = ?", employee, requester);
	}
	private UUID user() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", id,
				"09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L)), passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, HR, tenant, today.minusDays(1));
		return id;
	}
	private String login(UUID user) {
		String phone = jdbc.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, user);
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String token, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String base() { return "/api/workflow/tenants/" + tenant; }
	private void activeFlow(Map<String, Object> body) {
		var created = rest.postForEntity(base() + "/flows", auth(requesterToken, body), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(base() + "/flows/" + created.getBody().get("id") + "/activate", HttpMethod.PUT,
				auth(requesterToken, Map.of("effectiveFrom", today.toString())), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	@Test void fallsBackToFixedApproversAndNotifiesRequester() {
		activeFlow(Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE", "orgLevels", 2, "approverUserIds", List.of(fixed)));
		var response = rest.postForEntity(base() + "/requests", auth(requesterToken, Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(response.getBody()).containsEntry("approverSource", "FIXED_FALLBACK").containsEntry("currentApproverUserId", fixed.toString());
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = 'APPROVAL_CHAIN_FALLBACK'", Integer.class, requester)).isEqualTo(1));
		var decided = rest.postForEntity(base() + "/requests/" + response.getBody().get("id") + "/decisions", auth(fixedToken, Map.of("decision", "APPROVED")), Map.class);
		assertThat(decided.getBody()).containsEntry("status", "APPROVED");
	}

	@Test void rejectsSubmissionWhenFlowSaysSoAndLeavesNothingBehind() {
		activeFlow(Map.of("documentType", "LEAVE_REQUEST", "approverSource", "ORG_TREE", "orgLevels", 2));
		var response = rest.postForEntity(base() + "/requests", auth(requesterToken, Map.of("documentType", "LEAVE_REQUEST", "documentId", UUID.randomUUID())), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM approval_requests WHERE tenant_id = ?", Integer.class, tenant)).isZero();
	}
}
