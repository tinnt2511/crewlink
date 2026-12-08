package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Issue #77: tra thiết bị dùng chung nhiều nhân viên trong một ngày trực tiếp từ log chấm công (bỏ log bị hủy).
 */
@SuppressWarnings("unchecked")
class DeviceGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0001-000000000001");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant;
	private String adminToken;
	private final Instant noon = LocalDate.now(ZONE).atTime(12, 0).atZone(ZONE).toInstant();

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "DEV-" + tenant);
		for (String code : new String[] {"GRAPH_DEVICE_QUERY"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'graph') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", ADMIN, permission);
		}
		adminToken = login(ADMIN);
	}

	private UUID employee() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, tenant, "D" + id.toString().substring(0, 8), LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID role) {
		UUID employee = employee(), user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); if (jwt != null) headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private UUID insertPunch(UUID employee, String device, Instant at) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, source, direction, external_event_id, occurred_at, device_id, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 'DEVICE', 'IN', ?, ?, ?, now(), now())", id, tenant, employee, "e-" + id, java.sql.Timestamp.from(at), device);
		return id;
	}

	@Test void answersWhichDevicesPunchedForMoreThanNEmployeesInADay() {
		UUID a = employee(), b = employee(), c = employee(), loner = employee();
		insertPunch(a, "phone-shared01", noon); insertPunch(b, "phone-shared01", noon.plusSeconds(30));
		insertPunch(c, "phone-shared01", noon.plusSeconds(60)); insertPunch(c, "phone-shared01", noon.plusSeconds(90));
		insertPunch(a, "phone-pair0002", noon); insertPunch(b, "phone-pair0002", noon);
		insertPunch(loner, "phone-solo0003", noon);
		String path = "/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE);

		var three = rest.exchange(path + "&minEmployees=3", HttpMethod.GET, auth(adminToken, null), LIST);
		assertThat(three.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(three.getBody()).singleElement().satisfies(row -> {
			assertThat(row).containsEntry("deviceId", "phone-shared01").containsEntry("punches", 4);
			assertThat((List<Map<String, Object>>) row.get("employees")).hasSize(3);
		});
		var two = rest.exchange(path + "&minEmployees=2", HttpMethod.GET, auth(adminToken, null), LIST).getBody();
		assertThat(two).extracting(r -> r.get("deviceId")).containsExactly("phone-shared01", "phone-pair0002");
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE).minusDays(30), HttpMethod.GET, auth(adminToken, null), LIST).getBody()).isEmpty();
	}

	@Test void voidedPunchesDoNotCountAndKioskOnlyPunchesAreIgnored() {
		UUID a = employee(), b = employee(), c = employee();
		insertPunch(a, "phone-recon001", noon);
		UUID voided = insertPunch(b, "phone-recon001", noon.plusSeconds(5));
		UUID user = jdbc.queryForObject("SELECT id FROM users WHERE employee_id IN (SELECT id FROM employees WHERE tenant_id = ?) LIMIT 1", UUID.class, tenant);
		String path = "/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE);
		assertThat(rest.exchange(path, HttpMethod.GET, auth(adminToken, null), LIST).getBody()).hasSize(1);
		// HR hủy một log ở Postgres: có hiệu lực ngay, thiết bị không còn bị tính là dùng chung.
		jdbc.update("INSERT INTO attendance_punch_voids (id, tenant_id, punch_id, reason, voided_by, created_at, updated_at) VALUES (?, ?, ?, 'nhầm', ?, now(), now())", UUID.randomUUID(), tenant, voided, user);
		assertThat(rest.exchange(path, HttpMethod.GET, auth(adminToken, null), LIST).getBody()).isEmpty();
		// Lượt chấm chỉ có kiosk (không có thiết bị) không tạo dòng nào.
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, source, direction, external_event_id, occurred_at, kiosk_id, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 'DEVICE', 'IN', ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, c, "k-" + c, java.sql.Timestamp.from(noon), UUID.randomUUID());
		assertThat(rest.exchange(path, HttpMethod.GET, auth(adminToken, null), LIST).getBody()).isEmpty();
	}

	@Test void validatesAndEnforcesPermission() {
		String base = "/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE);
		assertThat(rest.exchange(base, HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(base, HttpMethod.GET, auth(login(EMPLOYEE_ROLE), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base + "&minEmployees=1", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/devices/shared", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}
}
