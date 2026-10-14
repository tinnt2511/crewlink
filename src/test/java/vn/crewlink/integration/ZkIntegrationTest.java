package vn.crewlink.integration;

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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

class ZkIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant, site, employee, other;
	private String token, sn, sn2;
	private LocalDate yesterday;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); site = UUID.randomUUID(); employee = UUID.randomUUID(); other = UUID.randomUUID();
		sn = "ZK" + UUID.randomUUID().toString().substring(0, 10); sn2 = "ZK" + UUID.randomUUID().toString().substring(0, 10);
		yesterday = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1);
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID(), user = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "ZK-" + tenant, "Công ty");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'U')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'CT', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		for (var e : Map.of(employee, "E1", other, "E2").entrySet())
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", e.getKey(), tenant, e.getValue(), LocalDate.of(2024, 1, 1));
		for (UUID e : List.of(employee, other))
			jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)",
					UUID.randomUUID(), e, unit, position, site, LocalDate.of(2024, 1, 1));
		for (String code : new String[] { "INTEGRATION_MANAGE", "INTEGRATION_INGEST" }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'integration') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ? ON CONFLICT DO NOTHING", HR, code);
		}
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String zk() { return "/api/integrations/tenants/" + tenant + "/zk"; }
	private Map<?, ?> register(String serial, String mode, String ips) {
		var body = new java.util.HashMap<String, Object>(Map.of("serialNumber", serial, "name", "Máy cổng", "workSiteId", site, "directionMode", mode));
		if (ips != null) body.put("allowedIps", ips);
		var response = rest.postForEntity(zk() + "/devices", auth(body), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
		return response.getBody();
	}
	private ResponseEntity2 push(String serial, String body) {
		HttpHeaders h = new HttpHeaders(); h.setContentType(MediaType.TEXT_PLAIN);
		var r = rest.postForEntity("/iclock/cdata?SN=" + serial + "&table=ATTLOG&Stamp=9999", new HttpEntity<>(body, h), String.class);
		return new ResponseEntity2(r.getStatusCode(), r.getBody());
	}
	private record ResponseEntity2(org.springframework.http.HttpStatusCode status, String body) {}
	private String stamp(LocalDate day, String time) { return day + " " + time; }
	private List<String> directions(String serial) {
		return jdbc.queryForList("SELECT direction FROM attendance_punches WHERE tenant_id = ? AND external_event_id LIKE ? ORDER BY occurred_at", String.class, tenant, "zk-" + serial + "-%");
	}

	@Test void deviceHandshakeAndAttendancePushWithPinMappingToggleAndIdempotency() {
		assertThat(rest.getForEntity("/iclock/cdata?SN=" + sn + "&options=all", String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN); // chưa đăng ký
		assertThat(rest.postForEntity(zk() + "/devices", HttpEntity.EMPTY, Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		register(sn, "STATUS", null);
		assertThat(rest.postForEntity(zk() + "/devices", auth(Map.of("serialNumber", sn, "name", "Trùng", "workSiteId", site, "directionMode", "STATUS")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		var hello = rest.getForEntity("/iclock/cdata?SN=" + sn + "&options=all&pushver=2.4.1", String.class);
		assertThat(hello.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(hello.getBody()).startsWith("GET OPTION FROM: " + sn).contains("TransFlag=TransData AttLog").contains("Realtime=1");
		assertThat(rest.getForEntity("/iclock/getrequest?SN=" + sn, String.class).getBody()).isEqualTo("OK");

		// PIN trùng mã nhân viên được ghép tự động; PIN 999 chưa có ai; log quá 7 ngày bị từ chối.
		String body = "E1\t" + stamp(yesterday, "08:00:00") + "\t0\t15\t0\t0\t0\n"
				+ "E1\t" + stamp(yesterday, "17:05:00") + "\t1\t15\t0\t0\t0\n"
				+ "999\t" + stamp(yesterday, "09:00:00") + "\t0\t1\t0\n"
				+ "E1\t" + stamp(yesterday.minusDays(20), "08:00:00") + "\t0\t15\t0\n"
				+ "rác không đúng định dạng\n";
		var first = push(sn, body);
		assertThat(first.status()).isEqualTo(HttpStatus.OK);
		assertThat(first.body()).isEqualTo("OK:5");
		assertThat(directions(sn)).containsExactly("IN", "OUT");
		assertThat(push(sn, body).body()).isEqualTo("OK:5"); // máy gửi lại: không tạo trùng
		assertThat(directions(sn)).hasSize(2);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM integration_zk_events WHERE tenant_id = ?", Integer.class, tenant)).isEqualTo(4);
		assertThat(jdbc.queryForObject("SELECT detail FROM integration_zk_events WHERE tenant_id = ? AND result = 'REJECTED'", String.class, tenant)).contains("7 ngày");
		// Ngày giờ máy được hiểu theo múi giờ công ty (UTC+7).
		assertThat(jdbc.queryForObject("SELECT min(occurred_at) FROM attendance_punches WHERE tenant_id = ?", java.sql.Timestamp.class, tenant).toInstant())
				.isEqualTo(yesterday.atTime(8, 0).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());

		var unmatched = rest.exchange(zk() + "/events?from=" + yesterday.minusDays(1) + "&to=" + yesterday + "&result=UNMATCHED", HttpMethod.GET, auth(null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(unmatched).hasSize(1).first().satisfies(e -> assertThat(e).containsEntry("pin", "999"));
		assertThat(rest.postForEntity(zk() + "/pins", auth(Map.of("pin", "999", "employeeId", employee)), Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.postForEntity(zk() + "/events/reprocess", auth(null), Map.class).getBody()).containsEntry("accepted", 1);
		assertThat(directions(sn)).hasSize(3);
		assertThat(rest.postForEntity(zk() + "/pins", auth(Map.of("pin", "555", "employeeId", UUID.randomUUID())), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

		// Máy chỉ gửi 0 cho mọi lần chấm: AUTO_TOGGLE đảo chiều theo lần chấm trước.
		register(sn2, "AUTO_TOGGLE", null);
		push(sn2, "E2\t" + stamp(yesterday, "07:58:00") + "\t0\t1\t0\nE2\t" + stamp(yesterday, "17:10:00") + "\t0\t1\t0\nE2\t" + stamp(yesterday, "17:11:00") + "\t0\t1\t0\n");
		assertThat(directions(sn2)).containsExactly("IN", "OUT", "IN");

		var devices = rest.exchange(zk() + "/devices", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(devices).hasSize(2).allSatisfy(d -> assertThat(d).containsEntry("online", true));
	}

	@Test void restrictsByIpAndEnabledFlag() {
		Map<?, ?> device = register(sn, "STATUS", "10.255.255.1");
		assertThat(rest.getForEntity("/iclock/cdata?SN=" + sn, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(push(sn, "E1\t" + stamp(yesterday, "08:00:00") + "\t0\t1\n").status()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(directions(sn)).isEmpty();
		var bad = rest.exchange(zk() + "/devices/" + device.get("id"), HttpMethod.PUT, auth(Map.of("name", "x", "directionMode", "STATUS", "allowedIps", "999.1.1.1", "enabled", true)), Map.class);
		assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var open = rest.exchange(zk() + "/devices/" + device.get("id"), HttpMethod.PUT, auth(Map.of("name", "x", "directionMode", "STATUS", "allowedIps", "127.0.0.0/8, ::1", "enabled", true)), Map.class);
		assertThat(open.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(push(sn, "E1\t" + stamp(yesterday, "08:00:00") + "\t0\t1\n").body()).isEqualTo("OK:1");
		rest.exchange(zk() + "/devices/" + device.get("id"), HttpMethod.PUT, auth(Map.of("name", "x", "directionMode", "STATUS", "allowedIps", "127.0.0.0/8, ::1", "enabled", false)), Map.class);
		assertThat(push(sn, "E1\t" + stamp(yesterday, "17:00:00") + "\t1\t1\n").status()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(directions(sn)).containsExactly("IN");
	}
}
