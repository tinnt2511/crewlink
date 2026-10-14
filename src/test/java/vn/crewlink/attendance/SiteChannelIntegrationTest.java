package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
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

class SiteChannelIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant, site, otherSite, employee;
	private String hrToken, workerToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); site = UUID.randomUUID(); otherSite = UUID.randomUUID(); employee = UUID.randomUUID();
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "CH-" + tenant, "Công ty");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'U')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		for (UUID s : List.of(site, otherSite))
			jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'CT', 10.0, 106.0, 200, 'ACTIVE')", s, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'NV', ?, 'ACTIVE')", employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, site, LocalDate.of(2024, 1, 1));
		for (String code : new String[] { "ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_PUNCH" }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'attendance') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ? ON CONFLICT DO NOTHING", HR, code);
		}
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = 'ATTENDANCE_PUNCH' ON CONFLICT DO NOTHING", EMPLOYEE_ROLE);
		hrToken = login(null, HR); workerToken = login(employee, EMPLOYEE_ROLE);
	}
	private String login(UUID employeeId, UUID role) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), id, role, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> as(String token, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String base() { return "/api/attendance/tenants/" + tenant; }
	@SuppressWarnings("unchecked")
	private Map<String, Object> post(String path, String token, Object body, HttpStatus expected) {
		var r = rest.postForEntity(base() + path, as(token, body), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(expected);
		return r.getBody();
	}
	private HttpStatus status(String path, String token, Object body) {
		return HttpStatus.valueOf(rest.postForEntity(base() + path, as(token, body), Map.class).getStatusCode().value());
	}
	private ResponseEntityHolder kioskQr(String key) {
		HttpHeaders h = new HttpHeaders(); if (key != null) h.set("X-Kiosk-Key", key);
		var r = rest.exchange("/api/kiosk/qr", HttpMethod.GET, new HttpEntity<>(h), new ParameterizedTypeReference<Map<String, Object>>() {});
		return new ResponseEntityHolder(HttpStatus.valueOf(r.getStatusCode().value()), r.getBody());
	}
	private record ResponseEntityHolder(HttpStatus status, Map<String, Object> body) {}

	@Test void wifiPunchRequiresRegisteredBssidOfAssignedSite() {
		assertThat(status("/punches/wifi", workerToken, Map.of("eventId", UUID.randomUUID().toString(), "direction", "IN", "bssid", "aa:bb:cc:00:11:22"))).isEqualTo(HttpStatus.FORBIDDEN); // chưa đăng ký
		assertThat(status("/worksites/" + site + "/wifi", workerToken, Map.of("bssid", "aa:bb:cc:00:11:22"))).isEqualTo(HttpStatus.FORBIDDEN); // nhân viên không cấu hình được
		assertThat(status("/worksites/" + site + "/wifi", hrToken, Map.of("bssid", "not-a-mac"))).isEqualTo(HttpStatus.BAD_REQUEST);
		Map<String, Object> wifi = post("/worksites/" + site + "/wifi", hrToken, Map.of("bssid", "AA-BB-CC-00-11-22", "ssid", "Cong-Truong"), HttpStatus.CREATED);
		assertThat(wifi).containsEntry("bssid", "aa:bb:cc:00:11:22"); // chuẩn hóa chữ thường, dấu hai chấm
		assertThat(status("/worksites/" + otherSite + "/wifi", hrToken, Map.of("bssid", "aa:bb:cc:00:11:22"))).isEqualTo(HttpStatus.CONFLICT); // một BSSID một công trình
		post("/worksites/" + otherSite + "/wifi", hrToken, Map.of("bssid", "de:ad:be:ef:00:01"), HttpStatus.CREATED);

		String event = UUID.randomUUID().toString();
		Map<String, Object> punch = post("/punches/wifi", workerToken, Map.of("eventId", event, "direction", "IN", "bssid", "AA:BB:CC:00:11:22"), HttpStatus.CREATED);
		assertThat(punch).containsEntry("source", "WIFI").containsEntry("direction", "IN");
		assertThat(post("/punches/wifi", workerToken, Map.of("eventId", event, "direction", "IN", "bssid", "aa:bb:cc:00:11:22"), HttpStatus.CREATED)).containsEntry("id", punch.get("id")); // gửi lại an toàn
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_punches WHERE employee_id = ? AND source = 'WIFI'", Integer.class, employee)).isEqualTo(1);
		// Wifi của công trình khác không phải nơi nhân viên được điều động.
		assertThat(status("/punches/wifi", workerToken, Map.of("eventId", UUID.randomUUID().toString(), "direction", "OUT", "bssid", "de:ad:be:ef:00:01"))).isEqualTo(HttpStatus.FORBIDDEN);
		var list = rest.exchange(base() + "/worksites/" + site + "/wifi", HttpMethod.GET, as(hrToken, null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(list).hasSize(1);
		assertThat(rest.exchange(base() + "/wifi/" + wifi.get("id"), HttpMethod.DELETE, as(hrToken, null), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(status("/punches/wifi", workerToken, Map.of("eventId", UUID.randomUUID().toString(), "direction", "OUT", "bssid", "aa:bb:cc:00:11:22"))).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void dynamicQrFromKioskIsAuthenticatedRotatingAndRevocable() {
		Map<String, Object> created = post("/kiosks", hrToken, Map.of("name", "Kiosk cổng 1", "workSiteId", site), HttpStatus.CREATED);
		String key = (String) created.get("key");
		@SuppressWarnings("unchecked") Map<String, Object> kiosk = (Map<String, Object>) created.get("kiosk");
		assertThat(key).startsWith("kk_");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_kiosks WHERE key_hash = ?", Integer.class, key)).isZero(); // chỉ lưu bản băm
		assertThat(kioskQr(null).status()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(kioskQr("kk_sai-key").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
		var qr = kioskQr(key);
		assertThat(qr.status()).isEqualTo(HttpStatus.OK);
		String token = (String) qr.body().get("token");
		assertThat(token).startsWith("v1." + kiosk.get("id"));
		assertThat((Integer) qr.body().get("secondsLeft")).isBetween(1, 30);

		assertThat(status("/punches/qr", workerToken, Map.of("token", token + "x", "eventId", UUID.randomUUID().toString(), "direction", "IN"))).isEqualTo(HttpStatus.FORBIDDEN); // sai chữ ký
		assertThat(status("/punches/qr", workerToken, Map.of("token", "rác", "eventId", UUID.randomUUID().toString(), "direction", "IN"))).isEqualTo(HttpStatus.BAD_REQUEST);
		String event = UUID.randomUUID().toString();
		Map<String, Object> punch = post("/punches/qr", workerToken, Map.of("token", token, "eventId", event, "direction", "IN"), HttpStatus.CREATED);
		assertThat(punch).containsEntry("source", "QR");
		assertThat(post("/punches/qr", workerToken, Map.of("token", token, "eventId", event, "direction", "IN"), HttpStatus.CREATED)).containsEntry("id", punch.get("id"));

		// Mã của kiosk thuộc công ty khác bị từ chối như mã sai.
		UUID otherTenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", otherTenant, "CH2-" + otherTenant, "Khác");
		assertThat(HttpStatus.valueOf(rest.postForEntity("/api/attendance/tenants/" + otherTenant + "/punches/qr", as(workerToken, Map.of("token", token, "eventId", UUID.randomUUID().toString(), "direction", "OUT")), Map.class).getStatusCode().value()))
				.isIn(HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);

		// Xoay key: key cũ và mã đã phát đều vô hiệu.
		Map<String, Object> rotated = post("/kiosks/" + kiosk.get("id") + "/rotate-key", hrToken, Map.of(), HttpStatus.OK);
		assertThat(kioskQr(key).status()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(status("/punches/qr", workerToken, Map.of("token", token, "eventId", UUID.randomUUID().toString(), "direction", "OUT"))).isEqualTo(HttpStatus.FORBIDDEN);
		String freshToken = (String) kioskQr((String) rotated.get("key")).body().get("token");
		assertThat(status("/punches/qr", workerToken, Map.of("token", freshToken, "eventId", UUID.randomUUID().toString(), "direction", "OUT"))).isEqualTo(HttpStatus.CREATED);

		// Tắt kiosk thì ngừng cấp mã và mã đang có không dùng được.
		var off = rest.exchange(base() + "/kiosks/" + kiosk.get("id"), HttpMethod.PUT, as(hrToken, Map.of("name", "Kiosk cổng 1", "enabled", false)), Map.class);
		assertThat(off.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(kioskQr((String) rotated.get("key")).status()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(status("/punches/qr", workerToken, Map.of("token", freshToken, "eventId", UUID.randomUUID().toString(), "direction", "IN"))).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(status("/kiosks", workerToken, Map.of("name", "x", "workSiteId", site))).isEqualTo(HttpStatus.FORBIDDEN);
	}
}
