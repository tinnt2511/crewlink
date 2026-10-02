package vn.crewlink.salary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.support.AbstractIntegrationTest;

class SalaryIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000002");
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
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "SAL-" + tenantId, "Salary Co");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, ?, ?, ?)",
				employeeId, tenantId, "NV-" + employeeId, "Nguyen Van Salary", LocalDate.now().minusYears(1));
		for (String code : new String[] { SalaryPermissions.SALARY_READ, SalaryPermissions.SALARY_WRITE }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'salary') ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR_ROLE, permission);
		}
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String password = "Salary@" + userId;
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode(password));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), userId, HR_ROLE, tenantId, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", password), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		return new HttpEntity<>(body, headers);
	}

	@Test
	void salaryHistoryClosesPreviousEffectiveDatedRecord() {
		String path = "/api/salary/tenants/" + tenantId + "/employees/" + employeeId + "/history";
		var first = rest.postForEntity(path, auth(Map.of("baseSalary", 1000, "allowance", 100, "currency", "VND",
				"effectiveFrom", LocalDate.now().minusMonths(3).toString(), "reason", "Initial")), Map.class);
		assertThat(first.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var second = rest.postForEntity(path, auth(Map.of("baseSalary", 1200, "allowance", 150, "currency", "VND",
				"effectiveFrom", LocalDate.now().plusDays(1).toString(), "reason", "Review")), Map.class);
		assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var history = rest.exchange(path, org.springframework.http.HttpMethod.GET, auth(null), Object[].class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(history.getBody()).hasSize(2);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM salary_records WHERE employee_id = ? AND effective_to IS NOT NULL", Integer.class, employeeId)).isEqualTo(1);
	}
}
