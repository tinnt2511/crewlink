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

class DependentIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE = UUID.fromString("00000000-0000-0000-0001-000000000004");

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;

	private UUID tenantId;
	private UUID employeeId;
	private String token;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		employeeId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "DEP-" + tenantId, "Công ty");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name) VALUES (?, ?, ?, ?)",
				employeeId, tenantId, "EMP-" + employeeId, "Nhân viên");
		token = login(HR, null);
	}

	private String login(UUID roleId, UUID scopeId) {
		UUID userId = UUID.randomUUID();
		String phone = "09" + Math.abs(userId.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), userId, roleId,
				scopeId, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		return new HttpEntity<>(body, headers);
	}

	private String path() { return "/api/employees/" + employeeId + "/dependents"; }

	private Map<String, Object> request() {
		Map<String, Object> body = new HashMap<>();
		body.put("fullName", "Nguyễn Văn Bé");
		body.put("relationship", "CHILD");
		body.put("birthDate", "2018-02-03");
		body.put("identityNumber", "012345678901");
		body.put("taxCode", "1234567890");
		body.put("deductionFrom", "2025-01-01");
		body.put("deductionTo", "2025-07-01");
		return body;
	}

	@Test
	void managesDependentWithEncryptedIdentityDateBoundaryAndArchive() {
		var created = rest.postForEntity(path(), auth(request()), Map.class);
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String id = (String) created.getBody().get("id");
		assertThat(created.getBody()).containsEntry("identityNumber", "012345678901")
				.containsEntry("taxCode", "1234567890");
		Map<String, Object> stored = jdbc.queryForMap("SELECT identity_number_enc, tax_code_enc FROM employee_dependents WHERE id = ?",
				UUID.fromString(id));
		assertThat((String) stored.get("identity_number_enc")).startsWith("v1:").doesNotContain("012345678901");
		assertThat((String) stored.get("tax_code_enc")).startsWith("v1:").doesNotContain("1234567890");

		var list = rest.exchange(path(), HttpMethod.GET, auth(null), List.class);
		assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map>) list.getBody()).hasSize(1);
		assertThat(((List<Map>) list.getBody()).getFirst()).containsEntry("identityNumber", null).containsEntry("taxCode", null);
		assertThat(rest.exchange(path() + "?atDate=2024-12-31", HttpMethod.GET, auth(null), List.class).getBody()).isEmpty();
		assertThat(rest.exchange(path() + "?atDate=2025-01-01", HttpMethod.GET, auth(null), List.class).getBody()).hasSize(1);
		assertThat(rest.exchange(path() + "?atDate=2025-07-01", HttpMethod.GET, auth(null), List.class).getBody()).isEmpty();

		Map<String, Object> updated = request();
		updated.put("fullName", "Nguyễn Văn Bé Mới");
		updated.put("identityNumber", null);
		updated.put("taxCode", "");
		updated.put("deductionTo", null);
		var changed = rest.exchange(path() + "/" + id, HttpMethod.PUT, auth(updated), Map.class);
		assertThat(changed.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(changed.getBody()).containsEntry("identityNumber", "012345678901")
				.containsEntry("taxCode", null).containsEntry("fullName", "Nguyễn Văn Bé Mới");
		assertThat(rest.exchange(path() + "/" + id, HttpMethod.GET, auth(null), Map.class).getBody())
				.containsEntry("identityNumber", "012345678901");
		assertThat(rest.exchange(path() + "?atDate=2025-07-01", HttpMethod.GET, auth(null), List.class).getBody()).hasSize(1);

		assertThat(rest.exchange(path() + "/" + id, HttpMethod.DELETE, auth(null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT archived_at IS NOT NULL FROM employee_dependents WHERE id = ?",
				Boolean.class, UUID.fromString(id))).isTrue();
		assertThat(rest.exchange(path(), HttpMethod.GET, auth(null), List.class).getBody()).isEmpty();
		assertThat(rest.exchange(path() + "/" + id, HttpMethod.GET, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void rejectsInvalidRequestsWithoutInsertingRows() {
		Map<String, Object> missingName = request();
		missingName.remove("fullName");
		assertThat(rest.postForEntity(path(), auth(missingName), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		Map<String, Object> invalidDate = request();
		invalidDate.put("deductionTo", "2025-01-01");
		assertThat(rest.postForEntity(path(), auth(invalidDate), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(path() + "?atDate=wrong", HttpMethod.GET, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_dependents WHERE employee_id = ?",
				Integer.class, employeeId)).isZero();
	}

	@Test
	void enforcesAuthenticationPermissionAndEmployeeScope() {
		assertThat(rest.getForEntity(path(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		token = login(EMPLOYEE, null);
		assertThat(rest.postForEntity(path(), auth(request()), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		token = login(HR, UUID.randomUUID());
		assertThat(rest.exchange(path(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity(path(), auth(request()), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void returnsNotFoundForUnknownEmployeeAndDependent() {
		assertThat(rest.exchange("/api/employees/" + UUID.randomUUID() + "/dependents",
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(path() + "/" + UUID.randomUUID(), HttpMethod.GET, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(path() + "/" + UUID.randomUUID(), HttpMethod.DELETE, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}
}
