package vn.crewlink.iam;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.support.AbstractIntegrationTest;

/** GET /api/me/session: quyền/role đọc từ DB (không phụ thuộc claim JWT) kèm nhãn và module. */
class SessionIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID userId;
	private UUID roleId;
	private String suffix;
	private String phone;
	private final String rawPassword = "Test@Session-12345";

	@BeforeEach
	void seed() {
		userId = UUID.randomUUID();
		roleId = UUID.randomUUID();
		suffix = userId.toString().substring(0, 8).toUpperCase();
		phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, ?)", roleId, "SESS_" + suffix, "Role test");
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from) VALUES (?, ?, ?, 'COMPANY', ?)",
				UUID.randomUUID(), userId, roleId, LocalDate.now().minusDays(1));
		grant("SESS_A_" + suffix, "Quyền A", "employee");
	}

	@Test
	void returnsRolesPermissionsWithLabelAndModule() {
		Map<String, Object> body = session(login()).getBody();

		assertThat((List<String>) body.get("roles")).containsExactly("SESS_" + suffix);
		assertThat(((Map<String, Object>) body.get("user")).get("phone")).isEqualTo(phone);
		assertThat((List<Map<String, Object>>) body.get("permissions")).containsExactly(
				Map.of("code", "SESS_A_" + suffix, "label", "Quyền A", "module", "employee"));
		assertThat(body).containsKey("settings");
	}

	@Test
	void permissionGrantedAfterLoginAppearsWithoutNewToken() {
		String token = login();
		grant("SESS_B_" + suffix, "Quyền B", "payroll");

		List<Map<String, Object>> permissions = (List<Map<String, Object>>) session(token).getBody().get("permissions");

		assertThat(permissions).extracting(p -> p.get("code")).containsExactlyInAnyOrder("SESS_A_" + suffix, "SESS_B_" + suffix);
	}

	@Test
	void requiresAuthentication() {
		ResponseEntity<Map> response = rest.getForEntity("/api/me/session", Map.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	private void grant(String code, String name, String module) {
		UUID permissionId = UUID.randomUUID();
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?)", permissionId, code, name, module);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?)", roleId, permissionId);
	}

	private String login() {
		ResponseEntity<Map> response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", rawPassword), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private ResponseEntity<Map> session(String token) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		ResponseEntity<Map> response = rest.exchange("/api/me/session", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response;
	}
}
