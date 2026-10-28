package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

class DailyAttendanceIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired AttendanceIngest ingest;
	@Autowired org.neo4j.driver.Driver neo4j;
	private UUID tenant, employee, site;
	private String token, shiftId;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); site = UUID.randomUUID();
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID(), user = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "DAY-" + tenant, "Công ty");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'SITE')", unit, tenant);
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Kỹ sư', 5)", position, unit, level);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'Công trình', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')", employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) "
				+ "VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), employee, unit, position, site, LocalDate.of(2024, 1, 1));
		for (String code : new String[] { "ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_PUNCH", "ATTENDANCE_CLOSE" }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'attendance') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
		var shift = rest.postForEntity(base() + "/shifts", auth(Map.of("code", "HC", "name", "Hành chính", "mode", "FIXED",
				"shiftStart", "08:00:00", "shiftEnd", "17:00:00", "breakMinutes", 60, "toleranceMinutes", 5)), Map.class);
		assertThat(shift.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(shift.getBody()).containsEntry("breakMinutes", 60).containsEntry("toleranceMinutes", 5);
		shiftId = (String) shift.getBody().get("id");
	}
	private <T> HttpEntity<T> auth(T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/attendance/tenants/" + tenant; }
	private void schedule(LocalDate from, LocalDate to) {
		var response = rest.postForEntity(base() + "/schedules", auth(Map.of("employeeId", employee, "from", from.toString(),
				"to", to.toString(), "shiftPatternIds", List.of(shiftId))), List.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.CREATED);
	}
	private void punch(LocalDate day, String time, String direction) {
		ingest.ingest(new AttendanceIngest.ExternalPunch(tenant, employee, site, "DEVICE", direction, UUID.randomUUID().toString(),
				day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant(), null, null));
	}
	private void leave(String kind, LocalDate day, Integer minutes) {
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, requested_minutes, reason, status) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, 'test', 'APPROVED')", UUID.randomUUID(), tenant, employee, kind, day, day, minutes);
	}
	private void recalc(LocalDate from, LocalDate to) {
		var response = rest.postForEntity(base() + "/daily/recalculate", auth(Map.of("from", from.toString(), "to", to.toString(), "employeeId", employee)), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
	}
	private List<Map<String, Object>> daily(LocalDate from, LocalDate to) {
		return rest.exchange(base() + "/daily?employeeId=" + employee + "&from=" + from + "&to=" + to, HttpMethod.GET, auth(null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
	}
	private Map<String, Object> dayRow(LocalDate day) {
		return daily(day, day).stream().findFirst().orElseThrow();
	}

	@Test void punchEventsRecalculateDailyAttendanceAndOvertimeNeedsApprovedRequest() {
		LocalDate day = LocalDate.now(ZONE).minusDays(2);
		schedule(day, day);
		punch(day, "08:10", "IN");
		// Sự kiện log tính lại công ngày bất đồng bộ (event-driven, TS-02).
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(dayRow(day)).containsEntry("status", "INCOMPLETE"));
		assertThat(dayRow(day).get("anomalies")).isEqualTo(List.of("MISSING_OUT"));
		var anomalies = rest.exchange(base() + "/anomalies?from=" + day + "&to=" + day, HttpMethod.GET, auth(null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(anomalies).hasSize(1);
		assertThat(anomalies.getFirst()).containsEntry("employeeCode", "E1");

		punch(day, "19:00", "OUT");
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(dayRow(day)).containsEntry("status", "PRESENT"));
		Map<String, Object> row = dayRow(day);
		assertThat(row).containsEntry("lateMinutes", 10).containsEntry("workedMinutes", 470).containsEntry("otWeekdayMinutes", 0);
		assertThat(row.get("anomalies")).isEqualTo(List.of("OT_WITHOUT_REQUEST")); // 120 phút làm thêm nhưng chưa có đơn

		leave("OVERTIME", day, 120);
		recalc(day, day);
		row = dayRow(day);
		assertThat(row).containsEntry("otWeekdayMinutes", 120);
		assertThat((List<?>) row.get("anomalies")).isEmpty();
		// Tổng OT tháng được đồng bộ sang Neo4j (Employee.otHours_YYYY_MM) để gợi ý thay ca biết hạn mức OT.
		String key = "otHours_" + String.format("%04d_%02d", day.getYear(), day.getMonthValue());
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (var session = neo4j.session()) {
				Double hours = session.run("MATCH (e:Employee {id: $id}) RETURN e[$key] AS h", Map.of("id", employee.toString(), "key", key))
						.single().get("h").asObject() instanceof Number n ? n.doubleValue() : null;
				assertThat(hours).isEqualTo(2.0);
			}
		});
	}

	@Test void daysBeforeHireDateGetNoDailyRowOrAnomaly() {
		LocalDate first = LocalDate.now(ZONE).minusDays(5), hire = LocalDate.now(ZONE).minusDays(3);
		jdbc.update("UPDATE employees SET hired_at = ? WHERE id = ?", hire, employee);
		schedule(first, hire);
		recalc(first, hire);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_daily WHERE employee_id = ? AND work_date < ?",
				Integer.class, employee, hire)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM attendance_daily WHERE employee_id = ? AND work_date = ?",
				Integer.class, employee, hire)).isEqualTo(1);
	}

	@Test void approvedLeaveAndExplanationResolveDaysAndForbiddenInputsAreRejected() {
		LocalDate leaveDay = LocalDate.now(ZONE).minusDays(4), forgotDay = LocalDate.now(ZONE).minusDays(3);
		schedule(leaveDay, forgotDay);
		leave("ANNUAL", leaveDay, null);
		jdbc.update("INSERT INTO attendance_explanations (id, tenant_id, employee_id, work_date, reason, status, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, 'Quên chấm', 'APPROVED', now(), now())", UUID.randomUUID(), tenant, employee, forgotDay);
		recalc(leaveDay, forgotDay);
		assertThat(dayRow(leaveDay)).containsEntry("workCode", "P").containsEntry("status", "LEAVE");
		assertThat(dayRow(forgotDay)).containsEntry("workCode", "X").containsEntry("workedMinutes", 480);
		assertThat((List<?>) dayRow(forgotDay).get("anomalies")).isEmpty();
		var tooLong = rest.postForEntity(base() + "/daily/recalculate", auth(Map.of("from", "2026-01-01", "to", "2026-12-31")), Map.class);
		assertThat(tooLong.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base() + "/daily?employeeId=" + employee + "&from=" + leaveDay + "&to=" + forgotDay, HttpMethod.GET, HttpEntity.EMPTY, Object.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test void monthClosureFreezesOvertimeNightAndLeaveTotalsIntoMonthLines() {
		YearMonth month = YearMonth.now(ZONE).minusMonths(1);
		LocalDate workday = month.atDay(10), leaveDay = month.atDay(11);
		jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, work_site_id, shift_pattern_id, work_date, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, employee, site, UUID.fromString(shiftId), workday);
		jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, work_site_id, shift_pattern_id, work_date, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, employee, site, UUID.fromString(shiftId), leaveDay);
		for (var entry : Map.of("IN", "08:00", "OUT", "22:45").entrySet()) {
			Instant at = workday.atTime(LocalTime.parse(entry.getValue())).atZone(ZONE).toInstant();
			jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, external_event_id, occurred_at, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 'DEVICE', ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, employee, site, entry.getKey(), UUID.randomUUID().toString(), java.sql.Timestamp.from(at));
		}
		leave("OVERTIME", workday, 345);
		leave("ANNUAL", leaveDay, null);
		var closed = rest.postForEntity(base() + "/month-closures", auth(Map.of("year", month.getYear(), "month", month.getMonthValue())), Map.class);
		assertThat(closed.getStatusCode()).as("%s", closed.getBody()).isEqualTo(HttpStatus.CREATED);
		Map<String, Object> line = jdbc.queryForMap("SELECT ot_weekday_minutes, night_minutes, paid_leave_days, absent_days "
				+ "FROM attendance_month_lines WHERE employee_id = ?", employee);
		assertThat(line.get("ot_weekday_minutes")).isEqualTo(345); // 17:00–22:45
		assertThat(line.get("night_minutes")).isEqualTo(45);       // 22:00–22:45
		assertThat((java.math.BigDecimal) line.get("paid_leave_days")).isEqualByComparingTo("1");
		assertThat(line.get("absent_days")).isEqualTo(0);
		// Sau khi chốt, tính lại bị bỏ qua để không phá snapshot.
		var after = rest.postForEntity(base() + "/daily/recalculate", auth(Map.of("from", workday.toString(), "to", workday.toString(), "employeeId", employee)), Map.class);
		assertThat(after.getBody()).containsEntry("skippedClosedDays", 1).containsEntry("days", 0);
	}
}
