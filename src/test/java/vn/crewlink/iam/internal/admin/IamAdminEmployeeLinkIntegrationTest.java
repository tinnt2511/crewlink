package vn.crewlink.iam.internal.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.iam.IamPermissions;
import vn.crewlink.support.AbstractIntegrationTest;

class IamAdminEmployeeLinkIntegrationTest extends AbstractIntegrationTest {
	private static final UUID ADMIN_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000001");

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;

	private UUID employeeId;
	private UUID replacementEmployeeId;
	private UUID adminUserId;
	private UUID unlinkedUserId;
	private String adminToken;

	@BeforeEach
	void seed() {
		UUID tenantId = UUID.randomUUID();
		employeeId = UUID.randomUUID();
		replacementEmployeeId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "IAM-" + tenantId, "IAM Test");
		seedEmployee(tenantId, employeeId);
		seedEmployee(tenantId, replacementEmployeeId);

		UUID adminPermissionId = UUID.randomUUID();
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'iam') ON CONFLICT (code) DO NOTHING",
				adminPermissionId, IamPermissions.IAM_ADMIN, "Quản trị IAM");
		adminPermissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, IamPermissions.IAM_ADMIN);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
				ADMIN_ROLE_ID, adminPermissionId);

		adminUserId = seedUser(true);
		unlinkedUserId = seedUser(false);
		adminToken = login(adminUserId);
	}

	@Test
	void adminCanLinkAndChangeEmployeeWithoutReturningUnrelatedAccountData() {
		ResponseEntity<Map<String, Object>> linked = putEmployee(adminUserId, employeeId, adminToken);
		assertThat(linked.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(linked.getBody()).containsEntry("userId", adminUserId.toString())
				.containsEntry("employeeId", employeeId.toString())
				.containsOnlyKeys("userId", "employeeId");
		assertThat(employeeFor(adminUserId)).isEqualTo(employeeId);

		ResponseEntity<Map<String, Object>> changed = putEmployee(adminUserId, replacementEmployeeId, adminToken);
		assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(employeeFor(adminUserId)).isEqualTo(replacementEmployeeId);
	}

	@Test
	void adminCanUnlinkEmployee() {
		assertThat(putEmployee(adminUserId, employeeId, adminToken).getStatusCode()).isEqualTo(HttpStatus.OK);

		ResponseEntity<Void> response = rest.exchange("/api/iam/admin/users/{id}/employee", HttpMethod.DELETE,
				authorized(null, adminToken), Void.class, adminUserId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(employeeFor(adminUserId)).isNull();
	}

	@Test
	void missingEmployeeReturnsNotFoundAndDoesNotChangeTheLink() {
		ResponseEntity<Map<String, Object>> response = putEmployee(adminUserId, UUID.randomUUID(), adminToken);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		ResponseEntity<Map<String, Object>> malformed = rest.exchange("/api/iam/admin/users/{id}/employee", HttpMethod.PUT,
				authorized(Map.of("employeeId", "not-a-uuid"), adminToken), mapResponseType(), adminUserId);
		assertThat(malformed.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(employeeFor(adminUserId)).isNull();
	}

	@Test
	void employeeCanOnlyBeLinkedToOneAccount() {
		assertThat(putEmployee(adminUserId, employeeId, adminToken).getStatusCode()).isEqualTo(HttpStatus.OK);

		ResponseEntity<Map<String, Object>> response = putEmployee(unlinkedUserId, employeeId, adminToken);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(employeeFor(unlinkedUserId)).isNull();
		assertThatThrownBy(() -> jdbc.update("UPDATE users SET employee_id = ? WHERE id = ?", employeeId, unlinkedUserId))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void userMustExistAndEndpointRequiresIamAdmin() {
		assertThat(putEmployee(UUID.randomUUID(), employeeId, adminToken).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(putEmployee(adminUserId, employeeId, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

		UUID regularUserId = seedUser(false);
		String regularToken = login(regularUserId);
		assertThat(putEmployee(adminUserId, employeeId, regularToken).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	private void seedEmployee(UUID tenantId, UUID id) {
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name) VALUES (?, ?, ?, ?)",
				id, tenantId, "EMP-" + id, "Test Employee");
	}

	private UUID seedUser(boolean admin) {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String password = "Test@" + userId;
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode(password));
		if (admin) {
			jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from) VALUES (?, ?, ?, 'COMPANY', ?)",
					UUID.randomUUID(), userId, ADMIN_ROLE_ID, LocalDate.now().minusDays(1));
		}
		return userId;
	}

	private String login(UUID userId) {
		String phone = Objects.requireNonNull(jdbc.queryForObject("SELECT phone FROM users WHERE id = ?", String.class, userId));
		String password = "Test@" + userId;
		ResponseEntity<Map<String, Object>> response = rest.exchange("/api/auth/login", HttpMethod.POST,
				new HttpEntity<>(Map.of("phone", phone, "password", password)), mapResponseType());
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return Objects.requireNonNull(response.getBody()).get("accessToken").toString();
	}

	private ResponseEntity<Map<String, Object>> putEmployee(UUID userId, UUID targetEmployeeId, String token) {
		return rest.exchange("/api/iam/admin/users/{id}/employee", HttpMethod.PUT,
				authorized(Map.of("employeeId", targetEmployeeId), token), mapResponseType(), userId);
	}

	private ParameterizedTypeReference<Map<String, Object>> mapResponseType() {
		return new ParameterizedTypeReference<>() {};
	}

	private HttpEntity<?> authorized(Object body, String token) {
		HttpHeaders headers = new HttpHeaders();
		if (token != null) headers.setBearerAuth(token);
		return new HttpEntity<>(body, headers);
	}

	private UUID employeeFor(UUID userId) {
		return jdbc.queryForObject("SELECT employee_id FROM users WHERE id = ?", UUID.class, userId);
	}
}
