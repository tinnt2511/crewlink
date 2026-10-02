package vn.crewlink.employee;

import static org.assertj.core.api.Assertions.assertThat;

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

class EmergencySocialIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID employeeId;
	private UUID tenantId;
	private String token;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID(); employeeId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "ES-" + tenantId, "Công ty");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, birth_date, phone, email, address) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", employeeId, tenantId, "ES-" + employeeId,
				"Nguyễn An", LocalDate.of(1990, 5, 6), "0901234567", "an@example.com", "Địa chỉ riêng");
		for (String code : List.of(EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_READ,
				EmployeePermissions.EMPLOYEE_EMERGENCY_CONTACT_WRITE, EmployeePermissions.EMPLOYEE_SOCIAL_READ)) {
			jdbc.update("INSERT INTO permissions (id, code, name) VALUES (?, ?, ?) ON CONFLICT (code) DO NOTHING",
				UUID.randomUUID(), code, code);
			UUID permissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permissionId);
			if (code.equals(EmployeePermissions.EMPLOYEE_SOCIAL_READ))
				jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
						EMPLOYEE_ROLE, permissionId);
		}
		token = login(HR, null);
	}

	private String login(UUID roleId, UUID scopeId) {
		UUID userId = UUID.randomUUID();
		String phone = "09" + Math.abs(userId.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), userId, roleId, scopeId, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token);
		return new HttpEntity<>(body, headers);
	}

	private String contacts() { return "/api/employees/" + employeeId + "/emergency-contacts"; }
	private String social() { return "/api/employees/" + employeeId + "/social-profile"; }
	private String visibility() { return "/api/employees/" + employeeId + "/social-visibility"; }

	private Map<String, Object> contact(String phone) {
		Map<String, Object> body = new HashMap<>();
		body.put("fullName", "Trần Bình"); body.put("relationship", "Anh trai"); body.put("phone", phone);
		body.put("alternatePhone", null); body.put("notes", "Gọi ngoài giờ");
		return body;
	}

	@Test
	void managesEmergencyContactsAndKeepsOnePrimary() {
		var first = rest.postForEntity(contacts(), auth(contact("0901111111")), Map.class);
		assertThat(first.getStatusCode()).as("response: %s", first.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(first.getBody()).containsEntry("primary", true);
		String firstId = (String) first.getBody().get("id");
		String secondId = (String) rest.postForEntity(contacts(), auth(contact("0902222222")), Map.class).getBody().get("id");
		assertThat(rest.exchange(contacts(), HttpMethod.GET, auth(null), List.class).getBody()).hasSize(2);
		assertThat(rest.exchange(contacts() + "/" + firstId, HttpMethod.GET, auth(null), Map.class).getBody())
				.containsEntry("phone", "0901111111");
		assertThat(rest.exchange(contacts() + "/" + firstId, HttpMethod.DELETE, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.exchange(contacts() + "/" + secondId + "/primary", HttpMethod.PUT, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_emergency_contacts "
				+ "WHERE employee_id = ? AND is_primary AND archived_at IS NULL", Integer.class, employeeId)).isEqualTo(1);
		Map<String, Object> changed = contact("0903333333"); changed.put("fullName", "Trần Bình Mới");
		assertThat(rest.exchange(contacts() + "/" + firstId, HttpMethod.PUT, auth(changed), Map.class).getBody())
				.containsEntry("phone", "0903333333");
		assertThat(rest.exchange(contacts() + "/" + firstId, HttpMethod.DELETE, auth(null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange(contacts() + "/" + secondId, HttpMethod.DELETE, auth(null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange(contacts(), HttpMethod.GET, auth(null), List.class).getBody()).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_emergency_contacts WHERE employee_id = ? AND archived_at IS NOT NULL",
				Integer.class, employeeId)).isEqualTo(2);
	}

	@Test
	void rejectsInvalidContactAndUnauthorizedAccess() {
		assertThat(rest.getForEntity(contacts(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(contacts(), auth(contact("bad")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(contacts() + "/" + UUID.randomUUID(), HttpMethod.GET, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange("/api/employees/" + UUID.randomUUID() + "/emergency-contacts",
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		token = login(EMPLOYEE_ROLE, null);
		assertThat(rest.exchange(contacts(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		token = login(HR, UUID.randomUUID());
		assertThat(rest.exchange(contacts(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void socialProjectionDefaultsPrivateAndOnlySharesOptedInFields() {
		assertThat(rest.getForEntity(social(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		Map<String, Object> before = rest.exchange(social(), HttpMethod.GET, auth(null), Map.class).getBody();
		assertThat(before).containsKeys("id", "fullName").doesNotContainKeys("phone", "email", "birthDate", "address",
				"nationalId", "bankAccounts", "emergencyContacts");
		assertThat(rest.exchange(visibility(), HttpMethod.GET, auth(null), Map.class).getBody())
				.containsEntry("phone", false).containsEntry("email", false).containsEntry("birthDate", false);
		var updated = rest.exchange(visibility(), HttpMethod.PUT,
				auth(Map.of("phone", true, "email", false, "birthDate", true)), Map.class);
		assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
		Map<String, Object> after = rest.exchange(social(), HttpMethod.GET, auth(null), Map.class).getBody();
		assertThat(after).containsEntry("phone", "0901234567").containsEntry("birthDate", "1990-05-06")
				.doesNotContainKeys("email", "address", "nationalId", "bankAccounts", "emergencyContacts");
		assertThat(jdbc.queryForObject("SELECT social_phone_visible FROM employees WHERE id = ?", Boolean.class, employeeId)).isTrue();
		assertThat(rest.exchange(visibility(), HttpMethod.PUT,
				auth(Map.of("phone", false, "email", false, "birthDate", false)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.OK);
		assertThat(rest.exchange(social(), HttpMethod.GET, auth(null), Map.class).getBody())
				.doesNotContainKeys("phone", "email", "birthDate");
	}

	@Test
	void socialVisibilityRequiresValidPayloadPermissionAndScope() {
		assertThat(rest.exchange(visibility(), HttpMethod.PUT,
				auth(Map.of("phone", true, "email", false)), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/employees/" + UUID.randomUUID() + "/social-profile",
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		token = login(EMPLOYEE_ROLE, null);
		assertThat(rest.exchange(visibility(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(visibility(), HttpMethod.PUT,
				auth(Map.of("phone", true, "email", true, "birthDate", true)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		token = login(HR, UUID.randomUUID());
		assertThat(rest.exchange(social(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}
}
