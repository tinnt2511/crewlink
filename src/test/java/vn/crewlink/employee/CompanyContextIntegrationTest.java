package vn.crewlink.employee;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.support.AbstractIntegrationTest;

/** Chế độ MULTIPLE (mặc định): ưu tiên công ty của nhân viên, không có thì công ty đầu tiên. */
class CompanyContextIntegrationTest extends AbstractIntegrationTest {

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@Autowired
	private TestRestTemplate rest;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PasswordEncoder passwordEncoder;

	private String login(UUID employeeId) {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String password = "CompanyCtx@" + userId;
		jdbc.update("INSERT INTO users (id, employee_id, phone, password_hash, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				userId, employeeId, phone, passwordEncoder.encode(password));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from) VALUES (?, ?, ?, 'COMPANY', ?)",
				UUID.randomUUID(), userId, HR_ROLE_ID, LocalDate.now().minusDays(1));
		ResponseEntity<Map> resp = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", password), Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) resp.getBody().get("accessToken");
	}

	private ResponseEntity<Map> context(String token) {
		HttpHeaders headers = new HttpHeaders();
		if (token != null) headers.setBearerAuth(token);
		return rest.exchange("/api/me/company-context", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
	}

	private UUID newTenant(String label) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", id, label + "-" + id, "Công ty " + label);
		return id;
	}

	@Test
	void usesEmployeeCompanyInMultipleMode() {
		newTenant("A");
		UUID own = newTenant("B");
		UUID employeeId = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, ?, ?, ?)",
				employeeId, own, "NV-" + employeeId, "Nhân viên B", LocalDate.now().minusYears(1));

		ResponseEntity<Map> resp = context(login(employeeId));

		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(resp.getBody()).containsEntry("mode", "MULTIPLE").containsEntry("source", "EMPLOYEE")
				.containsEntry("companyId", own.toString());
	}

	@Test
	void fallsBackToFirstCompanyWithoutEmployee() {
		newTenant("C");
		UUID first = jdbc.queryForObject("SELECT id FROM tenants ORDER BY created_at, id LIMIT 1", UUID.class);

		ResponseEntity<Map> resp = context(login(null));

		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(resp.getBody()).containsEntry("source", "FIRST").containsEntry("companyId", first.toString());
	}

	@Test
	void requiresAuthentication() {
		assertThat(context(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
