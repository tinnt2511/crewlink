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

/**
 * Nguồn của từng ngày công trong tháng đã chốt: đọc liên kết đã ghi lúc tính công ({@link AttendanceProvenance}); ngày chưa có liên kết (tháng chốt
 * trước khi có bảng ghi nhận) được dựng lại một lần và lưu với nhãn DERIVED để phân biệt với bản ghi lại. {@link #rebuild} là đường dựng lại thuần
 * (không đọc, không ghi liên kết đã lưu) dùng để đối chiếu drift; xem {@link AttendanceLineageQuery}.
 */
@Service
class AttendanceLineageService implements AttendanceLineageQuery {
	private record PunchRow(UUID id, String direction, String source, Instant at, UUID voidId, UUID manualId) {}
	private final JdbcTemplate jdbc;
	private final ShiftPatternRepository patterns;
	private final DailyAttendanceService daily;
	private final AttendanceProvenance provenance;
	AttendanceLineageService(JdbcTemplate jdbc, ShiftPatternRepository patterns, DailyAttendanceService daily, AttendanceProvenance provenance) {
		this.jdbc = jdbc; this.patterns = patterns; this.daily = daily; this.provenance = provenance;
	}

	/**
	 * Qua ngày công mà điều chỉnh đã tác động (liên kết nguồn gốc ghi lúc tính công); điều chỉnh chưa có liên kết (tháng chốt trước khi có bảng ghi nhận)
	 * dùng ngày của chính log bị tác động theo múi giờ công ty.
	 */
	@Override
	@Transactional(readOnly = true)
	public java.util.Optional<AdjustmentRef> adjustment(UUID tenantId, UUID adjustmentId) {
		var recorded = jdbc.query("""
				SELECT d.employee_id, d.work_date FROM attendance_daily_sources s JOIN attendance_daily d ON d.id = s.daily_id
				 WHERE s.source_id = ? AND s.source_type IN ('MANUAL', 'VOID') AND d.tenant_id = ? LIMIT 1
				""", (rs, n) -> new AdjustmentRef(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class)), adjustmentId, tenantId).stream().findFirst();
		if (recorded.isPresent()) return recorded;
		ZoneId zone = daily.zone(tenantId);
		return jdbc.query("""
				SELECT p.employee_id, p.occurred_at FROM attendance_punches p
				 WHERE p.tenant_id = ? AND (p.id IN (SELECT punch_id FROM attendance_punch_voids WHERE id = ?)
				                           OR p.id IN (SELECT punch_id FROM attendance_manual_entries WHERE id = ?))
				""", (rs, n) -> new AdjustmentRef(rs.getObject(1, UUID.class), rs.getObject(2, java.time.OffsetDateTime.class).toInstant().atZone(zone).toLocalDate()),
				tenantId, adjustmentId, adjustmentId).stream().findFirst();
	}

	/** Không readOnly vì ngày chưa có liên kết được backfill (ghi DERIVED) ngay lần đọc đầu tiên. */
	@Override
	@Transactional
	public List<Month> month(UUID tenantId, int year, int month, Collection<UUID> employeeIds) {
		return build(tenantId, year, month, employeeIds, true);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Month> rebuild(UUID tenantId, int year, int month, Collection<UUID> employeeIds) {
		return build(tenantId, year, month, employeeIds, false);
	}

	private List<Month> build(UUID tenantId, int year, int month, Collection<UUID> employeeIds, boolean stored) {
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
		for (var entry : snapshots.entrySet()) {
			List<Day> days = stored ? recorded(tenantId, entry.getKey(), ym, zone, shifts) : derive(tenantId, entry.getKey(), ym, zone, shifts);
			result.add(new Month(entry.getValue(), entry.getKey(), days));
		}
		return result;
	}

	/** Liên kết đã lưu; ngày nào chưa có thì dựng lại, lưu DERIVED rồi trả cùng. */
	private List<Day> recorded(UUID tenantId, UUID employeeId, YearMonth ym, ZoneId zone, Map<UUID, DailyCalculator.Shift> shifts) {
		List<UUID> dailyIds = jdbc.queryForList("SELECT id FROM attendance_daily WHERE tenant_id = ? AND employee_id = ? AND work_date BETWEEN ? AND ?", UUID.class,
				tenantId, employeeId, ym.atDay(1), ym.atEndOfMonth());
		Map<UUID, List<AttendanceProvenance.Stored>> byDaily = new HashMap<>();
		for (var row : provenance.load(dailyIds)) byDaily.computeIfAbsent(row.dailyId(), k -> new ArrayList<>()).add(row);
		List<Day> days = new ArrayList<>();
		List<Day> missing = null;
		for (UUID dailyId : dailyIds) {
			if (byDaily.containsKey(dailyId)) continue;
			if (missing == null) missing = derive(tenantId, employeeId, ym, zone, shifts);
			Day derived = missing.stream().filter(d -> d.dailyId().equals(dailyId)).findFirst().orElse(null);
			if (derived == null) continue;
			provenance.replace(Map.of(dailyId, links(derived)), AttendanceProvenance.DERIVED);
			days.add(derived);
		}
		Map<UUID, LocalDate> dates = new HashMap<>();
		jdbc.query("SELECT id, work_date FROM attendance_daily WHERE tenant_id = ? AND employee_id = ? AND work_date BETWEEN ? AND ?",
				rs -> { dates.put(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class)); }, tenantId, employeeId, ym.atDay(1), ym.atEndOfMonth());
		byDaily.forEach((dailyId, rows) -> days.add(day(dailyId, dates.get(dailyId), rows)));
		days.sort(java.util.Comparator.comparing(Day::workDate));
		return days;
	}

	private static Day day(UUID dailyId, LocalDate date, List<AttendanceProvenance.Stored> rows) {
		List<Source> sources = new ArrayList<>(); List<Adjustment> adjustments = new ArrayList<>();
		for (var r : rows) {
			var l = r.link();
			switch (l.type()) {
				case AttendanceProvenance.ROSTER -> sources.add(new Source(ROSTER, l.id(), null, null));
				case AttendanceProvenance.PUNCH -> sources.add(new Source(PUNCH, l.id(), r.direction() + "|" + r.punchSource(), r.at()));
				case AttendanceProvenance.LEAVE -> sources.add(new Source(REQUEST, l.id(), r.leaveKind(), null));
				case AttendanceProvenance.EXPLANATION -> sources.add(new Source(REQUEST, l.id(), "EXPLANATION", null));
				default -> adjustments.add(new Adjustment(l.id(), l.type(), l.related()));
			}
		}
		return new Day(dailyId, date, rows.getFirst().origin(), sources, adjustments);
	}

	private static List<AttendanceProvenance.Link> links(Day day) {
		List<AttendanceProvenance.Link> links = new ArrayList<>();
		for (Source s : day.sources())
			links.add(new AttendanceProvenance.Link(s.kind().equals(REQUEST) ? (s.detail().equals("EXPLANATION") ? AttendanceProvenance.EXPLANATION : AttendanceProvenance.LEAVE) : s.kind(), s.id(), null));
		for (Adjustment a : day.adjustments()) links.add(new AttendanceProvenance.Link(a.kind(), a.id(), a.punchId()));
		return links;
	}

	private List<Day> derive(UUID tenantId, UUID employeeId, YearMonth ym, ZoneId zone, Map<UUID, DailyCalculator.Shift> shifts) {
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
					days.add(new Day(dailyId, date, DERIVED, sources, adjustments));
				}, tenantId, employeeId, from, to);
		return days;
	}

	private static DailyCalculator.Shift shiftOf(UUID[] schedule, Map<UUID, DailyCalculator.Shift> shifts) {
		return schedule == null ? null : shifts.get(schedule[1]);
	}
}
