package vn.crewlink.leave;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import vn.crewlink.platform.SettingService;
import vn.crewlink.support.AbstractIntegrationTest;

class LeaveIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired SettingService settings;
	private UUID tenant, employee;
	private String token;
	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "LEAVE-" + tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')",
				employee, tenant, LocalDate.of(2020, 1, 1));
		for (String code : new String[] {"LEAVE_READ", "LEAVE_REQUEST", "WORKFLOW_READ", "WORKFLOW_CONFIGURE", "WORKFLOW_SUBMIT", "WORKFLOW_APPROVE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("WORKFLOW") ? "workflow" : "leave");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		token = login(UUID.randomUUID(), employee);
	}
	private String login(UUID user, UUID linkedEmployee) {
		String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"), linkedEmployee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { return auth(token, body); }
	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/leave/tenants/" + tenant; }
	@Test void tenantPolicyReservesAnnualDaysAndWorkflowApproves() {
		settings.setTenantSetting(tenant, LeaveSettings.ANNUAL_DAYS, 12);
		settings.setTenantSetting(tenant, LeaveSettings.SENIORITY_YEARS, 5);
		UUID approver = UUID.randomUUID(); String approverToken = login(approver, null);
		String flowBase = "/api/workflow/tenants/" + tenant;
		var flow = rest.postForEntity(flowBase + "/flows", auth(Map.of("documentType", "LEAVE_REQUEST",
				"approverUserIds", List.of(approver))), Map.class);
		assertThat(flow.getStatusCode()).as("%s", flow.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(flowBase + "/flows/" + flow.getBody().get("id") + "/activate", HttpMethod.PUT,
				auth(Map.of("effectiveFrom", LocalDate.now().toString())), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		LocalDate day = LocalDate.now().plusDays(7);
		while (day.getDayOfWeek().getValue() > 5) day = day.plusDays(1);
		var request = rest.postForEntity(base() + "/requests", auth(Map.of("kind", "ANNUAL", "startDate", day.toString(),
				"endDate", day.toString(), "reason", "Nghỉ phép")), Map.class);
		assertThat(request.getStatusCode()).as("%s", request.getBody()).isEqualTo(HttpStatus.CREATED);
		var balance = rest.exchange(base() + "/employees/" + employee + "/balance?year=" + day.getYear(),
				HttpMethod.GET, auth(null), Map.class);
		assertThat(balance.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(balance.getBody().get("pendingDays")).isEqualTo(1);
		assertThat(rest.postForEntity(base() + "/requests", auth(Map.of("kind", "ANNUAL", "startDate", day.toString(),
				"endDate", day.toString(), "reason", "Trùng")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.postForEntity(flowBase + "/requests/" + request.getBody().get("approvalRequestId") + "/decisions",
				auth(approverToken, Map.of("decision", "APPROVED", "comment", "Đồng ý")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.OK);
		UUID id = UUID.fromString((String) request.getBody().get("id"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject("SELECT status FROM leave_requests WHERE id = ?", String.class, id)).isEqualTo("APPROVED"));
	}
	@Test void validatesInputAuthenticationAndScope() {
		assertThat(rest.postForEntity(base() + "/requests", Map.of(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(base() + "/requests", auth(Map.of("kind", "MISSING", "startDate", "2026-01-01",
				"endDate", "2026-01-01", "reason", "Không hợp lệ")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base() + "/employees/" + UUID.randomUUID() + "/balance?year=2026",
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		UUID outsider = UUID.randomUUID(); String phone = "09" + Math.abs(outsider.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				outsider, phone, passwords.encode("Pass@123"));
		UUID noLeaveRole = UUID.randomUUID();
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, 'Không quyền phép')",
				noLeaveRole, "NO_LEAVE_" + outsider.toString().replace("-", ""));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), outsider,
				noLeaveRole, tenant, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(rest.exchange(base() + "/employees/" + employee + "/balance?year=2026", HttpMethod.GET,
				auth((String) login.getBody().get("accessToken"), null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}
}
