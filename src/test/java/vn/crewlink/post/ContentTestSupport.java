package vn.crewlink.post;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.LinkedMultiValueMap;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Seed dữ liệu cho test post/blog bằng JdbcTemplate (không qua migration) và đăng nhập thật qua /api/auth/login.
 * Nhân viên thường được gán phạm vi SELF để kiểm chứng họ vẫn thấy nội dung công ty mình.
 */
abstract class ContentTestSupport extends AbstractIntegrationTest {

	static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;

	UUID newTenant() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty nội dung')", id, "CNT-" + id);
		return id;
	}

	UUID newRole(String prefix, String... permissions) {
		UUID role = UUID.randomUUID();
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, ?)", role, prefix + "_" + role.toString().replace("-", ""), prefix);
		for (String code : permissions) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'post') ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", role, permission);
		}
		return role;
	}

	UUID newUser(UUID tenantId, String fullName, UUID role, String scopeType) {
		UUID employee = UUID.randomUUID();
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				employee, tenantId, "E-" + employee, fullName, LocalDate.of(2020, 1, 1));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phoneOf(user), passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, ?, ?, ?)",
				UUID.randomUUID(), user, role, scopeType, scopeType.equals("COMPANY") ? tenantId : null, LocalDate.now().minusDays(1));
		return user;
	}

	/** Đơn vị tổ chức (= "Group" của ADR-002) có hiệu lực từ năm 2020, {@code parent} null là đơn vị gốc. */
	UUID newUnit(UUID tenantId, String name, UUID parent) {
		UUID unit = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", unit, tenantId, "U-" + unit);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, ?, ?)",
				UUID.randomUUID(), unit, parent, name, LocalDate.of(2020, 1, 1));
		return unit;
	}

	/** Điều động chính của nhân viên gắn với tài khoản {@code user} vào đơn vị. */
	void assign(UUID user, UUID unit) {
		UUID employee = jdbc.queryForObject("SELECT employee_id FROM users WHERE id = ?", UUID.class, user);
		UUID level = UUID.randomUUID();
		UUID position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Nhân viên', 5)",
				position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) "
				+ "VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, LocalDate.of(2020, 1, 1));
	}

	String login(UUID user) {
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phoneOf(user), "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	static String phoneOf(UUID user) {
		return "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
	}

	static <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders();
		if (jwt != null) headers.setBearerAuth(jwt);
		return new HttpEntity<>(body, headers);
	}

	@SuppressWarnings("rawtypes")
	ResponseEntity<Map> send(HttpMethod method, String token, String path, Object body) {
		return rest.exchange(path, method, auth(token, body), Map.class);
	}

	@SuppressWarnings("rawtypes")
	ResponseEntity<Map> upload(String token, String path, String fileName, byte[] data) {
		var body = new LinkedMultiValueMap<String, Object>();
		body.add("file", new ByteArrayResource(data) {
			@Override
			public String getFilename() {
				return fileName;
			}
		});
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		if (token != null) headers.setBearerAuth(token);
		return rest.postForEntity(path, new HttpEntity<>(body, headers), Map.class);
	}
}
