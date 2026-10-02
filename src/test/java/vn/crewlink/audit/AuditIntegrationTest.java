package vn.crewlink.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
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

class AuditIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenantId;
	private UUID actorId;
	private String token;
	@BeforeEach void seed() {
		tenantId = UUID.randomUUID(); actorId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "AUD-" + tenantId, "Công ty");
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'AUDIT_READ', 'Xem audit', 'audit') ON CONFLICT (code) DO NOTHING", UUID.randomUUID());
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'AUDIT_READ'", UUID.class);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		String phone = "09" + Math.abs(actorId.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				actorId, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), actorId, HR, tenantId, LocalDate.now().minusDays(1));
		var login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	@Test void profileChangesAreAtomicAppendOnlyAndScoped() {
		var create = rest.postForEntity("/api/employees", auth(Map.of("tenantId", tenantId, "code", "E-" + UUID.randomUUID(),
				"fullName", "Nguyễn A", "phone", "0911111111", "hiredAt", "2024-01-01")), Map.class);
		assertThat(create.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		UUID employeeId = UUID.fromString((String) create.getBody().get("id"));
		var update = rest.exchange("/api/employees/" + employeeId, HttpMethod.PUT,
				auth(Map.of("fullName", "Nguyễn B", "phone", "0922222222")), Map.class);
		assertThat(update.getStatusCode()).isEqualTo(HttpStatus.OK);
		String path = "/api/audit/tenants/" + tenantId + "/records/EMPLOYEE/" + employeeId;
		var history = rest.exchange(path, HttpMethod.GET, auth(null), Object[].class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(history.getBody()).hasSize(2);
		assertThat(jdbc.queryForObject("SELECT actor_user_id FROM audit_entries WHERE aggregate_id = ? AND action = 'UPDATED'",
				UUID.class, employeeId)).isEqualTo(actorId);
		assertThat(jdbc.queryForObject("SELECT changed_fields FROM audit_entries WHERE aggregate_id = ? AND action = 'UPDATED'",
				String.class, employeeId)).isEqualTo("fullName,phone");
		assertThat(rest.getForEntity(path, Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange("/api/audit/tenants/" + UUID.randomUUID() + "/records/EMPLOYEE/" + employeeId,
				HttpMethod.GET, auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		UUID id = jdbc.queryForObject("SELECT id FROM audit_entries WHERE aggregate_id = ? LIMIT 1", UUID.class, employeeId);
		assertThatThrownBy(() -> jdbc.update("DELETE FROM audit_entries WHERE id = ?", id))
				.hasMessageContaining("audit_entries are append-only");
	}

	@Test void auditSearchReturnsPagedFilteredRecords() {
		var create = rest.postForEntity("/api/employees", auth(Map.of("tenantId", tenantId, "code", "E-" + UUID.randomUUID(),
				"fullName", "Nguyễn Search", "phone", "0933333333", "hiredAt", "2024-01-01")), Map.class);
		assertThat(create.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var result = rest.exchange("/api/audit/tenants/" + tenantId + "/records?type=EMPLOYEE&action=CREATED&page=0&size=10",
				HttpMethod.GET, auth(null), Map.class);
		assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(result.getBody()).containsKeys("items", "total", "page", "size");
		assertThat(((Number) result.getBody().get("total")).longValue()).isGreaterThanOrEqualTo(1L);
	}
}
