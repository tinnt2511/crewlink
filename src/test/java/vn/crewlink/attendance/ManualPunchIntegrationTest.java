package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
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

class ManualPunchIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired AttendanceReportQuery report;
	private UUID tenant, employee, site, hrUser;
	private String hrToken, plainToken;
	private LocalDate day;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); site = UUID.randomUUID(); hrUser = UUID.randomUUID();
		day = LocalDate.now(ZONE).minusDays(10); // quá 7 ngày: cổng ingest thường sẽ từ chối, chỉ HR nhập tay được
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID(), shift = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "MAN-" + tenant, "Công ty");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'U')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'CT', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'NV', ?, 'ACTIVE')", employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, site, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO attendance_shift_patterns (id, tenant_id, code, name, mode, shift_start, shift_end, created_at, updated_at) VALUES (?, ?, 'HC', 'HC', 'FIXED', '08:00', '17:00', now(), now())", shift, tenant);
		jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, work_site_id, shift_pattern_id, work_date, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, employee, site, shift, day);
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, external_event_id, occurred_at, created_at, updated_at) VALUES (?, ?, ?, ?, 'DEVICE', 'IN', ?, ?, now(), now())",
				UUID.randomUUID(), tenant, employee, site, UUID.randomUUID().toString(), java.sql.Timestamp.from(at(day, "08:00")));
		for (String code : new String[] { "ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_ADJUST", "ATTENDANCE_PUNCH" }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'attendance') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ? ON CONFLICT DO NOTHING", HR, code);
		}
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = 'ATTENDANCE_PUNCH' ON CONFLICT DO NOTHING", EMPLOYEE_ROLE);
		hrToken = login(hrUser, null, HR); plainToken = login(UUID.randomUUID(), employee, EMPLOYEE_ROLE);
		recalc();
	}
	private Instant at(LocalDate d, String time) { return d.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant(); }
	private String login(UUID id, UUID employeeId, UUID role) {
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), id, role, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> as(String token, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String base() { return "/api/attendance/tenants/" + tenant; }
	private void recalc() {
		rest.postForEntity(base() + "/daily/recalculate", as(hrToken, Map.of("from", day.toString(), "to", day.toString(), "employeeId", employee)), Map.class);
	}
	private Map<String, Object> dayRow() {
		return rest.exchange(base() + "/daily?employeeId=" + employee + "&from=" + day + "&to=" + day, HttpMethod.GET, as(hrToken, null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody().getFirst();
	}
	private ResponsePair post(String path, String token, Object body) {
		@SuppressWarnings("unchecked") var r = (org.springframework.http.ResponseEntity<Map<String, Object>>) (org.springframework.http.ResponseEntity<?>) rest.postForEntity(base() + path, as(token, body), Map.class);
		return new ResponsePair(HttpStatus.valueOf(r.getStatusCode().value()), r.getBody());
	}
	private record ResponsePair(HttpStatus status, Map<String, Object> body) {}
	private List<Map<String, Object>> punches() {
		return rest.exchange(base() + "/punches?employeeId=" + employee + "&from=" + day + "&to=" + day, HttpMethod.GET, as(hrToken, null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
	}
	private Map<String, Object> manualOut(String time) {
		return Map.of("employeeId", employee, "direction", "OUT", "occurredAt", at(day, time).toString(), "reason", "Quên chấm ra, có xác nhận của quản lý");
	}

	@Test void manualEntryCorrectionAndVoidKeepRawLogImmutableAndRecalculateDays() {
		assertThat(dayRow().get("anomalies")).isEqualTo(List.of("MISSING_OUT"));
		// Quyền, lý do và dữ liệu đầu vào.
		assertThat(post("/punches/manual", plainToken, manualOut("17:00")).status()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(post("/punches/manual", hrToken, Map.of("employeeId", employee, "direction", "OUT", "occurredAt", at(day, "17:00").toString(), "reason", "ngắn")).status()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(post("/punches/manual", hrToken, Map.of("employeeId", employee, "direction", "OUT", "occurredAt", Instant.now().plusSeconds(86400).toString(), "reason", "Giờ tương lai")).status()).isEqualTo(HttpStatus.BAD_REQUEST);

		var added = post("/punches/manual", hrToken, manualOut("17:00"));
		assertThat(added.status()).isEqualTo(HttpStatus.CREATED);
		assertThat(added.body()).containsEntry("source", "MANUAL").containsEntry("direction", "OUT");
		Map<String, Object> row = dayRow();
		assertThat(row).containsEntry("status", "PRESENT").containsEntry("workedMinutes", 540);
		assertThat((List<?>) row.get("anomalies")).isEmpty();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE tenant_id = ? AND action = 'MANUAL_CREATED'", Integer.class, tenant)).isEqualTo(1);

		// Sửa giờ ra thành 16:00: log gốc vẫn còn nguyên trong DB nhưng bị hủy, log mới thay thế.
		String originalId = (String) added.body().get("id");
		Instant originalTime = jdbc.queryForObject("SELECT occurred_at FROM attendance_punches WHERE id = ?", java.sql.Timestamp.class, UUID.fromString(originalId)).toInstant();
		var corrected = post("/punches/" + originalId + "/correct", hrToken, Map.of("occurredAt", at(day, "16:00").toString(), "reason", "Ra sớm theo đơn giấy"));
		assertThat(corrected.status()).isEqualTo(HttpStatus.OK);
		assertThat(corrected.body()).containsEntry("direction", "OUT");
		assertThat(jdbc.queryForObject("SELECT occurred_at FROM attendance_punches WHERE id = ?", java.sql.Timestamp.class, UUID.fromString(originalId)).toInstant()).isEqualTo(originalTime);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_punch_voids WHERE punch_id = ?", Integer.class, UUID.fromString(originalId))).isEqualTo(1);
		assertThat(punches()).extracting(p -> p.get("id")).doesNotContain(originalId).hasSize(2);
		assertThat(dayRow()).containsEntry("earlyMinutes", 60);
		assertThat(post("/punches/" + originalId + "/correct", hrToken, Map.of("occurredAt", at(day, "16:30").toString(), "reason", "Sửa lần hai")).status()).isEqualTo(HttpStatus.CONFLICT); // log gốc đã bị hủy

		// Hủy log thay thế: ngày công quay lại thiếu giờ ra; báo cáo xuất không còn log đã hủy.
		String replacementId = (String) corrected.body().get("id");
		assertThat(rest.postForEntity(base() + "/punches/" + replacementId + "/void", as(hrToken, Map.of("reason", "Nhập nhầm ngày")), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(dayRow().get("anomalies")).isEqualTo(List.of("MISSING_OUT"));
		assertThat(post("/punches/" + replacementId + "/void", hrToken, Map.of("reason", "Hủy lần hai")).status()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(report.punches(tenant, at(day, "00:00"), at(day.plusDays(1), "00:00"))).hasSize(1);

		var history = rest.exchange(base() + "/punch-adjustments?employeeId=" + employee + "&from=" + day + "&to=" + day, HttpMethod.GET, as(hrToken, null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(history).extracting(h -> h.get("kind")).containsExactlyInAnyOrder("MANUAL", "MANUAL", "VOID", "VOID");
		assertThat(history).allSatisfy(h -> assertThat(h.get("byUserId")).isEqualTo(hrUser.toString()));
		assertThat(rest.exchange(base() + "/punch-adjustments?from=" + day + "&to=" + day, HttpMethod.GET, as(plainToken, null), Object.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(post("/punches/" + UUID.randomUUID() + "/void", hrToken, Map.of("reason", "Không tồn tại")).status()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void closedMonthBlocksAdjustments() {
		jdbc.update("INSERT INTO attendance_month_closures (id, tenant_id, year, month, closed_by, closed_at, punch_count, created_at, updated_at) VALUES (?, ?, ?, ?, ?, now(), 0, now(), now())",
				UUID.randomUUID(), tenant, day.getYear(), day.getMonthValue(), hrUser);
		assertThat(post("/punches/manual", hrToken, manualOut("17:00")).status()).isEqualTo(HttpStatus.CONFLICT);
	}
}
