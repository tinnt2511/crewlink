package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendanceLineageQuery;

/** Dựng lại nguồn của từng ngày công trong tháng đã chốt; xem {@link AttendanceLineageQuery}. */
@Service
@Transactional(readOnly = true)
class AttendanceLineageService implements AttendanceLineageQuery {
	private record PunchRow(UUID id, String direction, String source, Instant at, UUID voidId, UUID manualId) {}
	private final JdbcTemplate jdbc;
	private final ShiftPatternRepository patterns;
	private final DailyAttendanceService daily;
	AttendanceLineageService(JdbcTemplate jdbc, ShiftPatternRepository patterns, DailyAttendanceService daily) {
		this.jdbc = jdbc; this.patterns = patterns; this.daily = daily;
	}

	@Override
	public List<Month> month(UUID tenantId, int year, int month, Collection<UUID> employeeIds) {
		if (employeeIds.isEmpty()) return List.of();
		Map<UUID, UUID> snapshots = new HashMap<>();
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT l.employee_id, l.id FROM attendance_month_lines l JOIN attendance_month_closures c ON c.id = l.closure_id "
					+ "WHERE c.tenant_id = ? AND c.year = ? AND c.month = ? AND l.employee_id = ANY (?)");
			ps.setObject(1, tenantId); ps.setInt(2, year); ps.setInt(3, month); ps.setArray(4, con.createArrayOf("uuid", employeeIds.toArray()));
			return ps;
		}, rs -> { snapshots.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)); });
		if (snapshots.isEmpty()) return List.of();
		ZoneId zone = daily.zone(tenantId);
		YearMonth ym = YearMonth.of(year, month);
		Map<UUID, DailyCalculator.Shift> shifts = new HashMap<>();
		for (ShiftPattern p : patterns.findByTenantIdOrderByCode(tenantId))
			shifts.put(p.getId(), new DailyCalculator.Shift(p.getShiftStart(), p.getShiftEnd(), p.getBreakMinutes(), p.getToleranceMinutes()));
		List<Month> result = new ArrayList<>();
		for (var entry : snapshots.entrySet()) result.add(employee(tenantId, entry.getKey(), entry.getValue(), ym, zone, shifts));
		return result;
	}

	private Month employee(UUID tenantId, UUID employeeId, UUID snapshotId, YearMonth ym, ZoneId zone, Map<UUID, DailyCalculator.Shift> shifts) {
		LocalDate from = ym.atDay(1), to = ym.atEndOfMonth();
		Map<LocalDate, UUID[]> schedule = new HashMap<>(); // ngày → {mã dòng phân ca, mã mẫu ca}
		jdbc.query("SELECT id, work_date, shift_pattern_id FROM attendance_schedules WHERE employee_id = ? AND work_date BETWEEN ? AND ?",
				rs -> { schedule.put(rs.getObject(2, LocalDate.class), new UUID[] {rs.getObject(1, UUID.class), rs.getObject(3, UUID.class)}); },
				employeeId, from.minusDays(1), to.plusDays(1));
		List<PunchRow> punches = jdbc.query("""
				SELECT p.id, p.direction, p.source, p.occurred_at, v.id, m.id FROM attendance_punches p
				LEFT JOIN attendance_punch_voids v ON v.punch_id = p.id LEFT JOIN attendance_manual_entries m ON m.punch_id = p.id
				WHERE p.tenant_id = ? AND p.employee_id = ? AND p.occurred_at >= ? AND p.occurred_at < ? ORDER BY p.occurred_at
				""", (rs, n) -> new PunchRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, java.time.OffsetDateTime.class).toInstant(),
				rs.getObject(5, UUID.class), rs.getObject(6, UUID.class)), tenantId, employeeId,
				java.sql.Timestamp.from(from.minusDays(1).atStartOfDay(zone).toInstant()), java.sql.Timestamp.from(to.plusDays(2).atStartOfDay(zone).toInstant()));
		List<Day> days = new ArrayList<>();
		jdbc.query("SELECT id, work_date FROM attendance_daily WHERE tenant_id = ? AND employee_id = ? AND work_date BETWEEN ? AND ? ORDER BY work_date",
				rs -> {
					UUID dailyId = rs.getObject(1, UUID.class); LocalDate date = rs.getObject(2, LocalDate.class);
					List<Source> sources = new ArrayList<>(); List<Adjustment> adjustments = new ArrayList<>();
					UUID[] today = schedule.get(date);
					if (today != null) sources.add(new Source(ROSTER, today[0], null, null));
					var window = DailyCalculator.window(date, zone, shiftOf(today, shifts), shiftOf(schedule.get(date.minusDays(1)), shifts), shiftOf(schedule.get(date.plusDays(1)), shifts));
					for (PunchRow p : punches) {
						if (p.at().isBefore(window[0]) || !p.at().isBefore(window[1])) continue;
						if (p.voidId() != null) adjustments.add(new Adjustment(p.voidId(), VOID, p.id()));
						else sources.add(new Source(PUNCH, p.id(), p.direction() + "|" + p.source(), p.at()));
						if (p.manualId() != null) adjustments.add(new Adjustment(p.manualId(), MANUAL, p.id()));
					}
					jdbc.query("SELECT id, kind FROM leave_requests WHERE tenant_id = ? AND employee_id = ? AND status = 'APPROVED' AND start_date <= ? AND end_date >= ?",
							r -> { sources.add(new Source(REQUEST, r.getObject(1, UUID.class), r.getString(2), null)); }, tenantId, employeeId, date, date);
					jdbc.query("SELECT id FROM attendance_explanations WHERE tenant_id = ? AND employee_id = ? AND work_date = ? AND status = 'APPROVED'",
							r -> { sources.add(new Source(REQUEST, r.getObject(1, UUID.class), "EXPLANATION", null)); }, tenantId, employeeId, date);
					days.add(new Day(dailyId, date, sources, adjustments));
				}, tenantId, employeeId, from, to);
		return new Month(snapshotId, employeeId, days);
	}

	private static DailyCalculator.Shift shiftOf(UUID[] schedule, Map<UUID, DailyCalculator.Shift> shifts) {
		return schedule == null ? null : shifts.get(schedule[1]);
	}
}
