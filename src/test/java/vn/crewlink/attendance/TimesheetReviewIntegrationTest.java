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
import vn.crewlink.platform.SettingService;
import vn.crewlink.support.AbstractIntegrationTest;

class TimesheetReviewIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired SettingService settings;
	private UUID tenant, site, parentUnit, unit, teamLead, manager, worker;
	private UUID leadUser, managerUser, workerUser;
	private String hrToken, leadToken, managerToken, workerToken;
	private YearMonth month;
	private LocalDate day, badDay;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); site = UUID.randomUUID(); parentUnit = UUID.randomUUID(); unit = UUID.randomUUID();
		teamLead = UUID.randomUUID(); manager = UUID.randomUUID(); worker = UUID.randomUUID();
		month = YearMonth.now(ZONE).minusMonths(1); day = month.atDay(10); badDay = month.atDay(11);
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "REV-" + tenant, "Công ty");
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'CT', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		for (UUID employee : List.of(teamLead, manager, worker))
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
					employee, tenant, "E" + employee.toString().substring(0, 6), "NV " + employee.toString().substring(0, 4), LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'PARENT')", parentUnit, tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'TEAM')", unit, tenant);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, NULL, 'Phòng sản xuất', ?, ?)",
				UUID.randomUUID(), parentUnit, manager, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, ?, 'Tổ 1', ?, ?)",
				UUID.randomUUID(), unit, parentUnit, teamLead, LocalDate.of(2024, 1, 1));
		UUID level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, effective_from) "
				+ "VALUES (?, ?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), worker, unit, position, site, LocalDate.of(2024, 1, 1));
		// HR có đủ quyền; tổ trưởng/quản lý/nhân viên chỉ có quyền xác nhận + chấm công, quyền thực tế do cây tổ chức quyết định.
		grant(HR_ROLE, "ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_CLOSE", "ATTENDANCE_CONFIRM", "ATTENDANCE_PUNCH");
		grant(EMPLOYEE_ROLE, "ATTENDANCE_CONFIRM", "ATTENDANCE_PUNCH");
		hrToken = login(null, HR_ROLE).token();
		var leadLogin = login(teamLead, EMPLOYEE_ROLE); leadUser = leadLogin.userId(); leadToken = leadLogin.token();
		var managerLogin = login(manager, EMPLOYEE_ROLE); managerUser = managerLogin.userId(); managerToken = managerLogin.token();
		var workerLogin = login(worker, EMPLOYEE_ROLE); workerUser = workerLogin.userId(); workerToken = workerLogin.token();
		UUID shift = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_shift_patterns (id, tenant_id, code, name, mode, shift_start, shift_end, created_at, updated_at) "
				+ "VALUES (?, ?, 'HC', 'HC', 'FIXED', '08:00', '17:00', now(), now())", shift, tenant);
		for (LocalDate d : List.of(day, badDay)) {
			jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, work_site_id, shift_pattern_id, work_date, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, worker, site, shift, d);
			punch(d, "08:00", "IN");
		}
		punch(day, "17:00", "OUT");
		recalc();
	}
	private void grant(UUID role, String... codes) {
		for (String code : codes) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'attendance') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", role, permission);
		}
	}
	private record Login(UUID userId, String token) {}
	private Login login(UUID employee, UUID role) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, role, tenant, LocalDate.now().minusDays(1));
		String token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
		return new Login(id, token);
	}
	private void awaitHistory(UUID recipient, String template) {
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
			assertThat(jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, recipient, template)).isGreaterThanOrEqualTo(1));
	}
	private void punch(LocalDate d, String time, String direction) {
		Instant at = d.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, external_event_id, occurred_at, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, 'DEVICE', ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, worker, site, direction, UUID.randomUUID().toString(), java.sql.Timestamp.from(at));
	}
	private <T> HttpEntity<T> as(String token, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(token); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/attendance/tenants/" + tenant; }
	private String review(String action) { return base() + "/reviews/" + unit + "/" + month.getYear() + "/" + month.getMonthValue() + "/" + action; }
	private HttpStatus post(String url, String token, Object body) {
		return HttpStatus.valueOf(rest.postForEntity(url, as(token, body), Map.class).getStatusCode().value());
	}
	private void recalc() {
		var r = rest.postForEntity(base() + "/daily/recalculate", as(hrToken, Map.of("from", month.atDay(1).toString(), "to", month.atEndOfMonth().toString())), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.OK);
	}
	private Map<String, Object> myReview(String token) {
		var list = rest.exchange(base() + "/reviews?year=" + month.getYear() + "&month=" + month.getMonthValue(), HttpMethod.GET, as(token, null),
				new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		return list.stream().filter(v -> v.get("orgUnitId").equals(unit.toString())).findFirst().orElseThrow();
	}

	@Test void confirmationFlowWithDisputesAndSegregationOfDuties() {
		// Phạm vi: chỉ trưởng đơn vị đúng cấp được xác nhận; HR xác nhận thay phải có lý do.
		assertThat(post(review("team-confirm"), managerToken, Map.of())).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(post(review("team-confirm"), workerToken, Map.of())).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(post(review("team-confirm"), hrToken, Map.of())).isEqualTo(HttpStatus.BAD_REQUEST);
		// Còn bất thường (thiếu giờ ra ngày 11) thì tổ trưởng chưa xác nhận được.
		assertThat(myReview(leadToken)).containsEntry("anomalyCount", 1).containsEntry("canTeamConfirm", true);
		assertThat(post(review("team-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.CONFLICT);
		punch(badDay, "17:00", "OUT"); recalc();
		assertThat(myReview(leadToken)).containsEntry("anomalyCount", 0);
		// Nhân viên chỉ thấy khiếu nại của mình; khiếu nại mở chặn xác nhận.
		var dispute = rest.postForEntity(base() + "/disputes", as(workerToken, Map.of("workDate", day.toString(), "reason", "Ra trễ do họp")), Map.class);
		assertThat(dispute.getStatusCode()).as("%s", dispute.getBody()).isEqualTo(HttpStatus.CREATED);
		awaitHistory(leadUser, "DISPUTE_SUBMITTED");
		assertThat(post(review("team-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.CONFLICT);
		assertThat(post(base() + "/disputes/" + dispute.getBody().get("id") + "/resolve", workerToken, Map.of("outcome", "REJECTED", "note", "x"))).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(post(base() + "/disputes/" + dispute.getBody().get("id") + "/resolve", leadToken, Map.of("outcome", "REJECTED", "note", "Dữ liệu đúng"))).isEqualTo(HttpStatus.OK);
		awaitHistory(workerUser, "DISPUTE_RESOLVED");

		assertThat(post(review("team-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.OK);
		assertThat(myReview(leadToken)).containsEntry("status", "TEAM_CONFIRMED");
		awaitHistory(managerUser, "TIMESHEET_AWAITING_MANAGER");
		assertThat(post(review("manager-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.FORBIDDEN); // tổ trưởng không tự duyệt cấp 2
		assertThat(post(review("manager-confirm"), managerToken, Map.of())).isEqualTo(HttpStatus.CONFLICT); // còn trong hạn khiếu nại
		// Khiếu nại được chấp nhận trong hạn: xác nhận cũ bị hủy, phải xác nhận lại.
		var second = rest.postForEntity(base() + "/disputes", as(workerToken, Map.of("workDate", day.toString(), "reason", "Thiếu OT")), Map.class);
		assertThat(second.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(post(base() + "/disputes/" + second.getBody().get("id") + "/resolve", leadToken, Map.of("outcome", "ACCEPTED", "note", "Sẽ chỉnh"))).isEqualTo(HttpStatus.OK);
		assertThat(myReview(leadToken)).containsEntry("status", "PENDING_TEAM");
		assertThat(post(review("team-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.OK);
		jdbc.update("UPDATE attendance_timesheet_reviews SET dispute_until = now() - interval '1 minute' WHERE org_unit_id = ?", unit);

		// Dữ liệu công đổi sau xác nhận (có đơn nghỉ phép mới được duyệt) thì quản lý không xác nhận được.
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, requested_minutes, reason, status) "
				+ "VALUES (?, ?, ?, 'ANNUAL', ?, ?, NULL, 'x', 'APPROVED')", UUID.randomUUID(), tenant, worker, badDay, badDay);
		recalc();
		assertThat(post(review("manager-confirm"), managerToken, Map.of())).isEqualTo(HttpStatus.CONFLICT);
		assertThat(post(review("return"), managerToken, Map.of("reason", "Công đã đổi"))).isEqualTo(HttpStatus.OK);
		awaitHistory(leadUser, "TIMESHEET_RETURNED");
		assertThat(post(review("team-confirm"), leadToken, Map.of())).isEqualTo(HttpStatus.OK);
		jdbc.update("UPDATE attendance_timesheet_reviews SET dispute_until = now() - interval '1 minute' WHERE org_unit_id = ?", unit);

		// Khi tenant bắt buộc xác nhận, HR không chốt được cho tới khi quản lý xác nhận.
		settings.setTenantSetting(tenant, AttendanceSettings.CONFIRMATION_REQUIRED, true);
		Map<String, Object> close = Map.of("year", month.getYear(), "month", month.getMonthValue());
		assertThat(post(base() + "/month-closures", hrToken, close)).isEqualTo(HttpStatus.CONFLICT);
		assertThat(post(review("manager-confirm"), managerToken, Map.of())).isEqualTo(HttpStatus.OK);
		assertThat(myReview(managerToken)).containsEntry("status", "MANAGER_CONFIRMED");
		assertThat(post(base() + "/disputes", workerToken, Map.of("workDate", day.toString(), "reason", "Muộn"))).isEqualTo(HttpStatus.CONFLICT);
		var closed = rest.postForEntity(base() + "/month-closures", as(hrToken, close), Map.class);
		assertThat(closed.getStatusCode()).as("%s", closed.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(post(review("return"), managerToken, Map.of("reason", "Sau chốt"))).isEqualTo(HttpStatus.CONFLICT);
	}
}
