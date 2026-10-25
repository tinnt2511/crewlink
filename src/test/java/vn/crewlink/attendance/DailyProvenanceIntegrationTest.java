package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Nguồn gốc ngày công (#93): engine công ghi lại tập log/đơn/phân ca/điều chỉnh thực sự dùng, đóng băng khi chốt tháng,
 * khớp với đường dựng lại, và tháng chốt cũ được backfill với nhãn DERIVED.
 */
class DailyProvenanceIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired AttendanceLineageQuery lineage;
	private UUID tenant, employee, site, shift, user;
	private String token;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); site = UUID.randomUUID(); user = UUID.randomUUID(); shift = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "PRV-" + tenant, "Công ty");
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, lat, lng, radius_m, status) VALUES (?, ?, 'Công trình', 10.0, 106.0, 200, 'ACTIVE')", site, tenant);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'E1', 'Nguyễn A', ?, 'ACTIVE')", employee, tenant, LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"ATTENDANCE_READ", "ATTENDANCE_CONFIGURE", "ATTENDANCE_CLOSE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'attendance') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
		var created = rest.postForEntity(base() + "/shifts", auth(Map.of("code", "HC", "name", "Hành chính", "mode", "FIXED", "shiftStart", "08:00:00", "shiftEnd", "17:00:00",
				"breakMinutes", 60, "toleranceMinutes", 5)), Map.class);
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		shift = UUID.fromString((String) created.getBody().get("id"));
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String base() { return "/api/attendance/tenants/" + tenant; }
	private UUID punch(LocalDate day, String time, String direction, String source) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, work_site_id, source, direction, external_event_id, occurred_at, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, now(), now())",
				id, tenant, employee, site, source, direction, id.toString(), java.sql.Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
		return id;
	}
	private UUID schedule(LocalDate day) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, work_site_id, shift_pattern_id, work_date, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, now(), now())", id, tenant, employee, site, shift, day);
		return id;
	}
	private UUID leave(String kind, LocalDate day, Integer minutes) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, requested_minutes, reason, status) VALUES (?, ?, ?, ?, ?, ?, ?, 'test', 'APPROVED')", id, tenant, employee, kind, day, day, minutes);
		return id;
	}
	private void recalc(LocalDate from, LocalDate to) {
		var response = rest.postForEntity(base() + "/daily/recalculate", auth(Map.of("from", from.toString(), "to", to.toString(), "employeeId", employee)), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
	}
	private Set<String> stored(LocalDate day) {
		return new HashSet<>(jdbc.queryForList("SELECT s.source_type || '|' || s.source_id || '|' || coalesce(s.related_id::text, '') || '|' || s.origin FROM attendance_daily_sources s "
				+ "JOIN attendance_daily d ON d.id = s.daily_id WHERE d.employee_id = ? AND d.work_date = ?", String.class, employee, day));
	}
	private Set<String> storedMonth() {
		return new HashSet<>(jdbc.queryForList("SELECT s.daily_id || '|' || s.source_type || '|' || s.source_id || '|' || coalesce(s.related_id::text, '') || '|' || s.origin FROM attendance_daily_sources s "
				+ "JOIN attendance_daily d ON d.id = s.daily_id WHERE d.employee_id = ?", String.class, employee));
	}
	/** Dạng so sánh bỏ nhãn origin và thứ tự: hai đường (ghi lại, dựng lại) chỉ khác nhau khi tập khóa khác nhau. */
	private static Set<String> normalized(AttendanceLineageQuery.Month month) {
		Set<String> out = new HashSet<>();
		for (var d : month.days()) {
			d.sources().forEach(s -> out.add(d.workDate() + "|" + s.kind() + "|" + s.id() + "|" + s.detail() + "|" + s.at()));
			d.adjustments().forEach(a -> out.add(d.workDate() + "|" + a.kind() + "|" + a.id() + "|" + a.punchId()));
		}
		return out;
	}
	private YearMonth closedMonthWithEverything() {
		YearMonth month = YearMonth.now(ZONE).minusMonths(1);
		LocalDate workday = month.atDay(10), leaveDay = month.atDay(11), explainDay = month.atDay(12);
		for (LocalDate d : List.of(workday, leaveDay, explainDay)) schedule(d);
		punch(workday, "08:00", "IN", "DEVICE");
		UUID voided = punch(workday, "08:05", "IN", "DEVICE");
		jdbc.update("INSERT INTO attendance_punch_voids (id, tenant_id, punch_id, reason, voided_by, created_at, updated_at) VALUES (?, ?, ?, 'nhập nhầm', ?, now(), now())", UUID.randomUUID(), tenant, voided, user);
		UUID manual = punch(workday, "17:30", "OUT", "MANUAL");
		jdbc.update("INSERT INTO attendance_manual_entries (id, tenant_id, punch_id, reason, created_by, created_at, updated_at) VALUES (?, ?, ?, 'quên chấm', ?, now(), now())", UUID.randomUUID(), tenant, manual, user);
		leave("OVERTIME", workday, 30);
		leave("ANNUAL", leaveDay, null);
		jdbc.update("INSERT INTO attendance_explanations (id, tenant_id, employee_id, work_date, reason, status, created_at, updated_at) VALUES (?, ?, ?, ?, 'Quên chấm', 'APPROVED', now(), now())", UUID.randomUUID(), tenant, employee, explainDay);
		var closed = rest.postForEntity(base() + "/month-closures", auth(Map.of("year", month.getYear(), "month", month.getMonthValue())), Map.class);
		assertThat(closed.getStatusCode()).as("%s", closed.getBody()).isEqualTo(HttpStatus.CREATED);
		return month;
	}

	@Test void recalculationRecordsTheSourcesItActuallyUsedAndReplacesThemOnTheNextRun() {
		LocalDate day = LocalDate.now(ZONE).minusDays(2);
		UUID roster = schedule(day);
		UUID in = punch(day, "08:00", "IN", "DEVICE"), out = punch(day, "17:00", "OUT", "DEVICE");
		recalc(day, day);
		assertThat(stored(day)).containsExactlyInAnyOrder("ROSTER|" + roster + "||RECORDED", "PUNCH|" + in + "||RECORDED", "PUNCH|" + out + "||RECORDED");
		UUID leaveId = leave("OVERTIME", day, 60);
		recalc(day, day);
		assertThat(stored(day)).contains("LEAVE|" + leaveId + "||RECORDED").hasSize(4);
		// Hủy một log rồi tính lại: log đó rời khỏi tập nguồn, thay bằng điều chỉnh VOID trỏ về nó (thay thế, không cộng dồn).
		UUID voidId = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punch_voids (id, tenant_id, punch_id, reason, voided_by, created_at, updated_at) VALUES (?, ?, ?, 'sai', ?, now(), now())", voidId, tenant, out, user);
		recalc(day, day);
		assertThat(stored(day)).doesNotContain("PUNCH|" + out + "||RECORDED").contains("VOID|" + voidId + "|" + out + "|RECORDED").hasSize(4);
		// Sự thật hiện hành khớp đường dựng lại: không còn khác biệt nào (không dùng bảng công đã chốt nên so ở mức bảng liên kết).
		assertThat(stored(day)).allMatch(s -> s.endsWith("RECORDED"));
	}

	@Test void closedMonthLinksAreFrozenAndMatchTheRebuildPath() {
		YearMonth month = closedMonthWithEverything();
		Set<String> frozen = storedMonth();
		assertThat(frozen).isNotEmpty().allMatch(s -> s.endsWith("|RECORDED"));
		var recorded = lineage.month(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst();
		var rebuilt = lineage.rebuild(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst();
		assertThat(recorded.days()).allMatch(d -> d.origin().equals(AttendanceLineageQuery.RECORDED));
		assertThat(rebuilt.days()).allMatch(d -> d.origin().equals(AttendanceLineageQuery.DERIVED));
		assertThat(normalized(recorded)).isNotEmpty().isEqualTo(normalized(rebuilt)); // không drift
		var kinds = normalized(recorded).stream().map(s -> s.split("\\|")[1]).collect(java.util.stream.Collectors.toSet());
		assertThat(kinds).contains("ROSTER", "PUNCH", "REQUEST", "MANUAL", "VOID");
		// Tính lại sau khi chốt bị bỏ qua nên liên kết bất biến.
		var after = rest.postForEntity(base() + "/daily/recalculate", auth(Map.of("from", month.atDay(1).toString(), "to", month.atEndOfMonth().toString(), "employeeId", employee)), Map.class);
		assertThat(after.getBody()).containsEntry("days", 0);
		assertThat(storedMonth()).isEqualTo(frozen);
		// Dữ liệu nguồn đổi sau chốt thì bản dựng lại lệch (drift) còn bản đã ghi giữ nguyên bằng chứng lúc tính.
		punch(month.atDay(10), "09:00", "IN", "DEVICE");
		var drifted = lineage.rebuild(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst();
		assertThat(normalized(drifted)).isNotEqualTo(normalized(recorded));
		assertThat(normalized(lineage.month(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst())).isEqualTo(normalized(recorded));
	}

	@Test void closedMonthWithoutRecordedLinksIsBackfilledAsDerivedAndKeptApartFromRecorded() {
		YearMonth month = closedMonthWithEverything();
		jdbc.update("DELETE FROM attendance_daily_sources WHERE daily_id IN (SELECT id FROM attendance_daily WHERE employee_id = ?)", employee); // như tháng chốt trước khi có bảng ghi nhận
		var backfilled = lineage.month(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst();
		assertThat(backfilled.days()).isNotEmpty().allMatch(d -> d.origin().equals(AttendanceLineageQuery.DERIVED));
		assertThat(storedMonth()).isNotEmpty().allMatch(s -> s.endsWith("|DERIVED"));
		assertThat(normalized(backfilled)).isEqualTo(normalized(lineage.rebuild(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst()));
		// Đọc lần sau lấy từ liên kết đã lưu, vẫn nhãn DERIVED, không nhân đôi.
		Set<String> once = storedMonth();
		var again = lineage.month(tenant, month.getYear(), month.getMonthValue(), List.of(employee)).getFirst();
		assertThat(again.days()).allMatch(d -> d.origin().equals(AttendanceLineageQuery.DERIVED));
		assertThat(storedMonth()).isEqualTo(once);
		// Chưa chốt thì không trả gì.
		assertThat(lineage.month(tenant, month.plusMonths(1).getYear(), month.plusMonths(1).getMonthValue(), List.of(employee))).isEmpty();
	}

	@Test void deletingADailyRowCascadesToItsSources() {
		LocalDate day = LocalDate.now(ZONE).minusDays(3);
		schedule(day);
		recalc(day, day);
		assertThat(stored(day)).isNotEmpty();
		jdbc.update("DELETE FROM attendance_schedules WHERE employee_id = ?", employee);
		recalc(day, day); // ngày không còn phân ca/log/đơn nên dòng công bị xóa
		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(storedMonth()).isEmpty());
	}
}
