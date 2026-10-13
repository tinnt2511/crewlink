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
import org.springframework.test.context.TestPropertySource;

import vn.crewlink.support.AbstractIntegrationTest;

/** Chế độ SINGLE: luôn công ty đầu tiên, kể cả khi nhân viên thuộc công ty khác. */
@TestPropertySource(properties = "crewlink.organization.company-mode=SINGLE")
class CompanyContextSingleModeIntegrationTest extends AbstractIntegrationTest {

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@Autowired
	private TestRestTemplate rest;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PasswordEncoder passwordEncoder;

	@Test
	void alwaysReturnsFirstCompany() {
		UUID other = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", other, "S-" + other, "Công ty khác");
		UUID first = jdbc.queryForObject("SELECT id FROM tenants ORDER BY created_at, id LIMIT 1", UUID.class);
		UUID employeeId = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, ?, ?, ?)",
				employeeId, other, "NV-" + employeeId, "Nhân viên", LocalDate.now().minusYears(1));
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String password = "CompanyCtx@" + userId;
		jdbc.update("INSERT INTO users (id, employee_id, phone, password_hash, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				userId, employeeId, phone, passwordEncoder.encode(password));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from) VALUES (?, ?, ?, 'COMPANY', ?)",
				UUID.randomUUID(), userId, HR_ROLE_ID, LocalDate.now().minusDays(1));
		String token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", password), Map.class)
				.getBody().get("accessToken");

		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		ResponseEntity<Map> resp = rest.exchange("/api/me/company-context", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(resp.getBody()).containsEntry("mode", "SINGLE").containsEntry("source", "FIRST")
				.containsEntry("companyId", first.toString());
	}
}
