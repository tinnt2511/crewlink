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

class BankAccountIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");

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
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "BANK-" + tenantId, "Công ty");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name) VALUES (?, ?, ?, ?)",
				employeeId, tenantId, "BANK-" + employeeId, "Nhân viên");
		for (String code : List.of(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_READ,
				EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE)) {
			jdbc.update("INSERT INTO permissions (id, code, name) VALUES (?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
					HR, permissionId);
		}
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

	private String path() { return "/api/employees/" + employeeId + "/bank-accounts"; }

	private Map<String, Object> account(String number) {
		Map<String, Object> body = new HashMap<>();
		body.put("bankName", "Ngân hàng ABC");
		body.put("bankCode", "ABC");
		body.put("branchName", "Hà Nội");
		body.put("accountHolderName", "NGUYEN VAN A");
		body.put("accountNumber", number);
		return body;
	}

	@Test
	void managesEncryptedAccountsAndPrimaryWithoutLosingPayrollTarget() {
		var first = rest.postForEntity(path(), auth(account("001234567890")), Map.class);
		assertThat(first.getStatusCode()).as("response: %s", first.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(first.getBody()).containsEntry("primary", true).containsEntry("accountNumber", "001234567890");
		String firstId = (String) first.getBody().get("id");
		var second = rest.postForEntity(path(), auth(account("009876543210")), Map.class);
		assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(second.getBody()).containsEntry("primary", false);
		String secondId = (String) second.getBody().get("id");
		Map<String, Object> stored = jdbc.queryForMap("SELECT account_number_enc, account_number_last4 FROM employee_bank_accounts WHERE id = ?",
				UUID.fromString(firstId));
		assertThat((String) stored.get("account_number_enc")).startsWith("v1:").doesNotContain("001234567890");
		assertThat(stored.get("account_number_last4")).isEqualTo("7890");

		var listed = rest.exchange(path(), HttpMethod.GET, auth(null), List.class);
		assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Map>) listed.getBody()).hasSize(2);
		assertThat((List<Map>) listed.getBody()).extracting(a -> a.get("accountNumber"))
				.containsExactlyInAnyOrder("••••7890", "••••3210");
		assertThat(rest.exchange(path() + "/" + firstId, HttpMethod.GET, auth(null), Map.class).getBody())
				.containsEntry("accountNumber", "001234567890");
		assertThat(rest.exchange(path() + "/" + firstId, HttpMethod.DELETE, auth(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);

		var promoted = rest.exchange(path() + "/" + secondId + "/primary", HttpMethod.PUT, auth(null), Map.class);
		assertThat(promoted.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(promoted.getBody()).containsEntry("primary", true);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_bank_accounts WHERE employee_id = ? AND is_primary AND archived_at IS NULL",
				Integer.class, employeeId)).isEqualTo(1);
		assertThat(rest.exchange(path() + "/" + secondId + "/primary", HttpMethod.PUT, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);

		Map<String, Object> correction = account("000000001234");
		correction.put("accountNumber", null);
		correction.put("bankName", "Ngân hàng mới");
		var updated = rest.exchange(path() + "/" + firstId, HttpMethod.PUT, auth(correction), Map.class);
		assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(updated.getBody()).containsEntry("accountNumber", "001234567890")
				.containsEntry("bankName", "Ngân hàng mới");
		assertThat(rest.exchange(path() + "/" + firstId, HttpMethod.DELETE, auth(null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange(path() + "/" + secondId, HttpMethod.DELETE, auth(null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_bank_accounts WHERE employee_id = ? AND archived_at IS NOT NULL",
				Integer.class, employeeId)).isEqualTo(2);
		assertThat(rest.exchange(path(), HttpMethod.GET, auth(null), List.class).getBody()).isEmpty();
	}

	@Test
	void addingAccountAsPrimaryDemotesTheExistingOneBeforeInsert() {
		String firstId = (String) rest.postForEntity(path(), auth(account("000000000001")), Map.class)
				.getBody().get("id");
		Map<String, Object> preferred = account("000000000002");
		preferred.put("primary", true);
		var created = rest.postForEntity(path(), auth(preferred), Map.class);
		assertThat(created.getStatusCode()).as("response: %s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(created.getBody()).containsEntry("primary", true);
		assertThat(rest.exchange(path() + "/" + firstId, HttpMethod.GET, auth(null), Map.class).getBody())
				.containsEntry("primary", false);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_bank_accounts WHERE employee_id = ? AND is_primary AND archived_at IS NULL",
				Integer.class, employeeId)).isEqualTo(1);
	}

	@Test
	void rejectsInvalidNumbersAndProtectsAccountOwnership() {
		Map<String, Object> missing = account("12345678");
		missing.remove("accountNumber");
		assertThat(rest.postForEntity(path(), auth(missing), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.postForEntity(path(), auth(account("12-345")), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		String id = (String) rest.postForEntity(path(), auth(account("001234567890")), Map.class).getBody().get("id");
		UUID anotherEmployee = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name) VALUES (?, ?, ?, ?)",
				anotherEmployee, tenantId, "BANK-" + anotherEmployee, "Nhân viên khác");
		assertThat(rest.exchange("/api/employees/" + anotherEmployee + "/bank-accounts/" + id,
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(path() + "/" + UUID.randomUUID(), HttpMethod.GET, auth(null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange("/api/employees/" + UUID.randomUUID() + "/bank-accounts",
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void requiresJwtBankPermissionAndEmployeeScope() {
		assertThat(rest.getForEntity(path(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		token = login(EMPLOYEE_ROLE, null);
		assertThat(rest.exchange(path(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity(path(), auth(account("12345678")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		token = login(HR, UUID.randomUUID());
		assertThat(rest.exchange(path(), HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity(path(), auth(account("12345678")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}
}
