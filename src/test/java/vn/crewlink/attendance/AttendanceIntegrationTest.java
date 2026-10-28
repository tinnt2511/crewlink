package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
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

class AttendanceIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired AttendanceIngest ingest;
	private UUID tenant;
	private UUID employee;
	private UUID site;
	private UUID user;
	private String token;
	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); site = UUID.randomUUID(); user = UUID.randomUUID();
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "ATT-" + tenant, "Công ty");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'SITE')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Kỹ sư', 5)", position, unit, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'Công trình', 10.0, 106.0, 200, 'ACTIVE')",
				site, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')",
				employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) "
				+ "VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, site, LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_PUNCH", "ATTENDANCE_CLOSE",
				"WORKFLOW_READ", "WORKFLOW_CONFIGURE", "WORKFLOW_SUBMIT", "WORKFLOW_APPROVE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("WORKFLOW") ? "workflow" : "attendance");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		// DB dùng chung giữa các test: test khác có thể đã cấp ATTENDANCE_ADJUST cho HR, làm hỏng kỳ vọng "chấm hộ bị cấm".
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id IN (SELECT id FROM permissions WHERE code = 'ATTENDANCE_ADJUST')", HR);
		token = login(user, employee);
	}
	private String login(UUID id, UUID employeeId) {
		String phone = "09" + Math.abs(id.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, HR, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { return auth(token, body); }
	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/attendance/tenants/" + tenant; }
	@Test void schedulesRotatingShiftsAndChecksWorksiteGpsIdempotently() {
		String[] ids = new String[2];
		for (int i = 0; i < 2; i++) {
			var response = rest.postForEntity(base() + "/shifts", auth(Map.of("code", "R" + i,
					"name", "Ca xoay " + i, "mode", "ROTATING", "shiftStart", "08:00:00", "shiftEnd", "17:00:00")), Map.class);
			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
			ids[i] = (String) response.getBody().get("id");
		}
		LocalDate from = LocalDate.now().plusDays(1);
		var schedule = rest.postForEntity(base() + "/schedules", auth(Map.of("employeeId", employee,
				"from", from.toString(), "to", from.plusDays(2).toString(), "shiftPatternIds", List.of(ids))), List.class);
		assertThat(schedule.getStatusCode()).as("%s", schedule.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(schedule.getBody()).hasSize(3);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_schedules WHERE employee_id = ? AND work_site_id = ?",
				Integer.class, employee, site)).isEqualTo(3);
		String event = UUID.randomUUID().toString();
		var inside = rest.postForEntity(base() + "/punches/gps", auth(Map.of("workSiteId", site,
				"eventId", event, "direction", "IN", "latitude", 10.0, "longitude", 106.0)), Map.class);
		assertThat(inside.getStatusCode()).as("%s", inside.getBody()).isEqualTo(HttpStatus.CREATED);
		var duplicate = rest.postForEntity(base() + "/punches/gps", auth(Map.of("workSiteId", site,
				"eventId", event, "direction", "IN", "latitude", 10.0, "longitude", 106.0)), Map.class);
		assertThat(duplicate.getBody().get("id")).isEqualTo(inside.getBody().get("id"));
		assertThat(rest.postForEntity(base() + "/punches/gps", auth(Map.of("workSiteId", site,
				"eventId", event, "direction", "IN", "latitude", 10.00001, "longitude", 106.0)),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.postForEntity(base() + "/punches/gps", auth(Map.of("workSiteId", site,
				"eventId", UUID.randomUUID().toString(), "direction", "OUT", "latitude", 11.0, "longitude", 106.0)),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity(base() + "/punches/gps", Map.of(), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_punches WHERE employee_id = ?", Integer.class, employee))
				.isEqualTo(1);
	}
	@Test void webPunchSkipsGeofenceAndRecordsActor() {
		var punch = rest.postForEntity(base() + "/punches/web", auth(Map.of("direction", "IN",
				"eventId", UUID.randomUUID().toString())), Map.class);
		assertThat(punch.getStatusCode()).as("%s", punch.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(punch.getBody().get("source")).isEqualTo("WEB");
		assertThat(punch.getBody().get("actorUserId")).isEqualTo(user.toString());
		assertThat(jdbc.queryForObject("SELECT actor_user_id FROM attendance_punches WHERE employee_id = ? AND source = 'WEB'",
				UUID.class, employee)).isEqualTo(user);
		assertThat(rest.postForEntity(base() + "/punches/web", auth(Map.of("employeeId", UUID.randomUUID().toString(),
				"direction", "OUT", "eventId", UUID.randomUUID().toString())), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}
	@Test void closesMonthWithImmutableWorkedMinutesSnapshot() {
		YearMonth month = YearMonth.now().minusMonths(1);
		ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
		LocalDate day = month.atDay(15);
		Instant in = day.atTime(LocalTime.of(8, 0)).atZone(zone).toInstant();
		Instant out = day.atTime(LocalTime.of(17, 0)).atZone(zone).toInstant();
		for (var entry : Map.of("IN", in, "OUT", out).entrySet())
			jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, "
					+ "external_event_id, occurred_at, created_at, updated_at) VALUES (?, ?, ?, ?, 'DEVICE', ?, ?, ?, now(), now())",
					UUID.randomUUID(), tenant, employee, site, entry.getKey(), UUID.randomUUID().toString(),
					java.sql.Timestamp.from(entry.getValue()));
		var closed = rest.postForEntity(base() + "/month-closures", auth(Map.of("year", month.getYear(),
				"month", month.getMonthValue())), Map.class);
		assertThat(closed.getStatusCode()).as("%s", closed.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(closed.getBody().get("punchCount")).isEqualTo(2);
		var lines = rest.exchange(base() + "/month-closures/" + month.getYear() + "/" + month.getMonthValue() + "/lines",
				HttpMethod.GET, auth(null), List.class);
		assertThat(lines.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((Map<String, Object>) lines.getBody().getFirst()).containsEntry("workedMinutes", 540).containsEntry("daysPresent", 1);
		assertThat(rest.postForEntity(base() + "/month-closures", auth(Map.of("year", month.getYear(),
				"month", month.getMonthValue())), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
	}
	@Test void closesMonthWithDuplicatePunchesUsingFirstInLastOut() {
		YearMonth month = YearMonth.now().minusMonths(1);
		ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
		LocalDate day = month.atDay(15);
		for (var entry : List.of(Map.entry("IN", LocalTime.of(8, 0)), Map.entry("IN", LocalTime.of(8, 5)),
				Map.entry("OUT", LocalTime.of(17, 0)), Map.entry("OUT", LocalTime.of(17, 10))))
			jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, "
					+ "external_event_id, occurred_at, created_at, updated_at) VALUES (?, ?, ?, ?, 'DEVICE', ?, ?, ?, now(), now())",
					UUID.randomUUID(), tenant, employee, site, entry.getKey(), UUID.randomUUID().toString(),
					java.sql.Timestamp.from(day.atTime(entry.getValue()).atZone(zone).toInstant()));
		var closed = rest.postForEntity(base() + "/month-closures", auth(Map.of("year", month.getYear(),
				"month", month.getMonthValue())), Map.class);
		assertThat(closed.getStatusCode()).as("%s", closed.getBody()).isEqualTo(HttpStatus.CREATED);
		var lines = rest.exchange(base() + "/month-closures/" + month.getYear() + "/" + month.getMonthValue() + "/lines",
				HttpMethod.GET, auth(null), List.class);
		assertThat((Map<String, Object>) lines.getBody().getFirst()).containsEntry("workedMinutes", 550).containsEntry("daysPresent", 1);
	}
	@Test void explanationUsesWorkflowAndProjectsApprovalResult() {
		UUID approver = UUID.randomUUID(); String approverToken = login(approver, null);
		String flowBase = "/api/workflow/tenants/" + tenant;
		var flow = rest.postForEntity(flowBase + "/flows", auth(Map.of("documentType", "ATTENDANCE_EXPLANATION",
				"approverUserIds", List.of(approver))), Map.class);
		assertThat(flow.getStatusCode()).as("%s", flow.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(flowBase + "/flows/" + flow.getBody().get("id") + "/activate", HttpMethod.PUT,
				auth(Map.of("effectiveFrom", LocalDate.now().toString())), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		var explanation = rest.postForEntity(base() + "/explanations", auth(Map.of("workDate", LocalDate.now().minusDays(1).toString(),
				"reason", "Quên giờ ra")), Map.class);
		assertThat(explanation.getStatusCode()).as("%s", explanation.getBody()).isEqualTo(HttpStatus.CREATED);
		String requestId = (String) explanation.getBody().get("approvalRequestId");
		assertThat(rest.postForEntity(flowBase + "/requests/" + requestId + "/decisions",
				auth(approverToken, Map.of("decision", "APPROVED", "comment", "Đồng ý")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);
		UUID explanationId = UUID.fromString((String) explanation.getBody().get("id"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject("SELECT status FROM attendance_explanations WHERE id = ?",
					String.class, explanationId)).isEqualTo("APPROVED"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, user, "EXPLANATION_DECISION")).isEqualTo(1));
	}
	@Test void explanationOnBehalfNeedsPermissionAndStoresTargetEmployee() {
		UUID approver = UUID.randomUUID(); login(approver, null);
		String flowBase = "/api/workflow/tenants/" + tenant;
		var flow = rest.postForEntity(flowBase + "/flows", auth(Map.of("documentType", "ATTENDANCE_EXPLANATION",
				"approverUserIds", List.of(approver))), Map.class);
		assertThat(rest.exchange(flowBase + "/flows/" + flow.getBody().get("id") + "/activate", HttpMethod.PUT,
				auth(Map.of("effectiveFrom", LocalDate.now().toString())), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		UUID other = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E2', 'Trần B', ?, 'ACTIVE')",
				other, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'ATTENDANCE_EXPLAIN_ON_BEHALF', 'ATTENDANCE_EXPLAIN_ON_BEHALF', 'attendance') ON CONFLICT (code) DO NOTHING",
				UUID.randomUUID());
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'ATTENDANCE_EXPLAIN_ON_BEHALF'", UUID.class);
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id = ?", HR, permission);
		Map<String, Object> body = Map.of("workDate", LocalDate.now().minusDays(1).toString(), "reason", "Quên chấm", "employeeId", other.toString());
		assertThat(rest.postForEntity(base() + "/explanations", auth(body), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		try {
			var created = rest.postForEntity(base() + "/explanations", auth(body), Map.class);
			assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
			assertThat(created.getBody()).containsEntry("employeeId", other.toString());
		}
		finally {
			jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id = ?", HR, permission);
		}
	}
	@Test void updatesShiftTimesButNotCodeOrMode() {
		Map<String, Object> body = new java.util.HashMap<>(Map.of("code", "HC", "name", "Hành chính", "mode", "FIXED",
				"shiftStart", "08:00:00", "shiftEnd", "05:00:00"));
		var created = rest.postForEntity(base() + "/shifts", auth(body), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		String id = (String) created.getBody().get("id");
		body.put("shiftEnd", "17:00:00");
		var updated = rest.exchange(base() + "/shifts/" + id, HttpMethod.PUT, auth(body), Map.class);
		assertThat(updated.getStatusCode()).as("%s", updated.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(updated.getBody()).containsEntry("shiftEnd", "17:00:00");
		body.put("code", "KHAC");
		assertThat(rest.exchange(base() + "/shifts/" + id, HttpMethod.PUT, auth(body), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
	}
	@Test void inactiveShiftCannotBeScheduledButCanBeReactivated() {
		var created = rest.postForEntity(base() + "/shifts", auth(Map.of("code", "OLD", "name", "Ca cũ", "mode", "FIXED",
				"shiftStart", "08:00:00", "shiftEnd", "17:00:00")), Map.class);
		String id = (String) created.getBody().get("id");
		assertThat(created.getBody()).containsEntry("active", true);
		var off = rest.exchange(base() + "/shifts/" + id + "/active", HttpMethod.PUT, auth(Map.of("active", false)), Map.class);
		assertThat(off.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(off.getBody()).containsEntry("active", false);
		LocalDate from = LocalDate.now().plusDays(1);
		Map<String, Object> schedule = Map.of("employeeId", employee, "from", from.toString(), "to", from.toString(), "shiftPatternIds", List.of(id));
		assertThat(rest.postForEntity(base() + "/schedules", auth(schedule), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		rest.exchange(base() + "/shifts/" + id + "/active", HttpMethod.PUT, auth(Map.of("active", true)), Map.class);
		assertThat(rest.postForEntity(base() + "/schedules", auth(schedule), List.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
	}
}
