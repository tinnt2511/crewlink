package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.AttendancePunchAccepted;
import vn.crewlink.attendance.OvertimeMonthChanged;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.catalog.HolidayQuery;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.leave.LeaveQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.SettingService;

/**
 * Điều phối engine công ngày (TS-01/02/03): nạp ca, log, đơn đã duyệt, ngày lễ rồi gọi {@link DailyCalculator}
 * và upsert {@code attendance_daily}. Tính lại theo sự kiện (log mới, đơn được duyệt, đổi lịch ca) cho
 * đúng một nhân viên vài ngày; tính cả tenant chỉ khi chốt tháng hoặc HR yêu cầu.
 */
@Service
class DailyAttendanceService {
	record Totals(int late, int early, int night, int otWeekday, int otRest, int otHoliday,
			BigDecimal paidLeaveDays, int absentDays) {}
	private static final int MAX_RANGE_DAYS = 62;
	private static final Set<String> LEAVE_KINDS = Set.of("ANNUAL", "UNPAID", "STATUTORY", "BUSINESS_TRIP");

	private final DailyAttendanceRepository daily;
	private final ShiftScheduleRepository schedules;
	private final ShiftPatternRepository patterns;
	private final AttendancePunchRepository punches;
	private final AttendanceExplanationRepository explanations;
	private final AttendanceMonthClosureRepository closures;
	private final LeaveQuery leave;
	private final HolidayQuery holidays;
	private final EmployeeQuery employees;
	private final SettingService settings;
	private final AttendanceAccess access;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	private final AttendanceProvenance provenance;
	private final AttendanceMonthGuard guard;
	DailyAttendanceService(DailyAttendanceRepository daily, ShiftScheduleRepository schedules, ShiftPatternRepository patterns,
			AttendancePunchRepository punches, AttendanceExplanationRepository explanations,
			AttendanceMonthClosureRepository closures, LeaveQuery leave, HolidayQuery holidays, EmployeeQuery employees,
			SettingService settings, AttendanceAccess access, AuditTrail audit, ApplicationEventPublisher events,
			AttendanceProvenance provenance, AttendanceMonthGuard guard) {
		this.daily = daily; this.schedules = schedules; this.patterns = patterns; this.punches = punches;
		this.explanations = explanations; this.closures = closures; this.leave = leave; this.holidays = holidays;
		this.employees = employees; this.settings = settings; this.access = access; this.audit = audit; this.events = events;
		this.provenance = provenance; this.guard = guard;
	}

	@Transactional
	RecalculateResult recalculate(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to, boolean force) {
		guard.lockRecalculation(tenantId);
		ZoneId zone = zone(tenantId);
		LocalDate today = LocalDate.now(zone);
		LocalDate end = to.isAfter(today) ? today : to;
		if (from.isAfter(end)) return new RecalculateResult(0, 0);
		Set<YearMonth> closed = new HashSet<>();
		if (!force)
			for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(end)); m = m.plusMonths(1))
				if (closures.existsByTenantIdAndYearAndMonth(tenantId, m.getYear(), m.getMonthValue())) closed.add(m);

		LocalDate dataFrom = from.minusDays(1), dataTo = end.plusDays(1);
		Map<UUID, Map<LocalDate, UUID>> shiftByDay = new HashMap<>();
		Map<UUID, Map<LocalDate, UUID>> scheduleIdByDay = new HashMap<>();
		var scheduleRows = employeeId == null ? schedules.findByTenantIdAndWorkDateBetween(tenantId, dataFrom, dataTo)
				: schedules.findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(tenantId, employeeId, dataFrom, dataTo);
		for (ShiftSchedule row : scheduleRows) {
			shiftByDay.computeIfAbsent(row.getEmployeeId(), k -> new HashMap<>()).put(row.getWorkDate(), row.getShiftPatternId());
			scheduleIdByDay.computeIfAbsent(row.getEmployeeId(), k -> new HashMap<>()).put(row.getWorkDate(), row.getId());
		}
		Map<UUID, DailyCalculator.Shift> shifts = new HashMap<>();
		for (ShiftPattern p : patterns.findByTenantIdOrderByCode(tenantId))
			shifts.put(p.getId(), new DailyCalculator.Shift(p.getShiftStart(), p.getShiftEnd(), p.getBreakMinutes(), p.getToleranceMinutes()));

		Instant punchFrom = dataFrom.atStartOfDay(zone).toInstant(), punchTo = dataTo.plusDays(1).atStartOfDay(zone).toInstant();
		Map<UUID, List<AttendancePunch>> punchesByEmployee = new HashMap<>();
		var punchRows = employeeId == null
				? punches.findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(tenantId, punchFrom, punchTo)
				: punches.findByTenantIdAndEmployeeIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(tenantId, employeeId, punchFrom, punchTo);
		for (AttendancePunch p : punchRows) punchesByEmployee.computeIfAbsent(p.getEmployeeId(), k -> new ArrayList<>()).add(p);

		Map<String, UUID> explained = new HashMap<>(); // khóa nhân viên|ngày → mã giải trình đã duyệt, để ghi nguồn gốc
		for (AttendanceExplanation x : explanations.findByTenantIdAndWorkDateBetween(tenantId, from, end))
			if (x.getStatus().equals("APPROVED") && (employeeId == null || x.getEmployeeId().equals(employeeId)))
				explained.put(x.getEmployeeId() + "|" + x.getWorkDate(), x.getId());
		// Log bị hủy không có trong punchRows nên điều chỉnh (hủy/nhập tay) nạp riêng; mỗi điều chỉnh gắn vào ngày có cửa sổ chứa giờ của log.
		Map<UUID, List<AttendanceProvenance.Adjustment>> adjustmentsByEmployee = provenance.adjustments(tenantId, employeeId, punchFrom, punchTo);
		var leaves = leave.approved(tenantId, employeeId, from, end);
		Set<LocalDate> holidayDates = holidays.dates(tenantId, from, end);
		Map<String, DailyAttendance> existing = new HashMap<>();
		var existingRows = employeeId == null ? daily.findByTenantIdAndWorkDateBetween(tenantId, from, end)
				: daily.findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(tenantId, employeeId, from, end);
		for (DailyAttendance d : existingRows) existing.put(d.getEmployeeId() + "|" + d.getWorkDate(), d);

		Set<UUID> subjects = new HashSet<>();
		if (employeeId != null) subjects.add(employeeId);
		else {
			subjects.addAll(shiftByDay.keySet()); subjects.addAll(punchesByEmployee.keySet());
			leaves.forEach(l -> subjects.add(l.employeeId())); existingRows.forEach(d -> subjects.add(d.getEmployeeId()));
		}
		// Ngày trước khi nhân viên vào làm không tính công ngày: lịch/ca xếp trước ngày vào làm sẽ không sinh "vắng không phép".
		Map<UUID, LocalDate> hiredAt = new HashMap<>();
		for (EmployeeQuery.Summary e : employees.summaries(subjects)) if (e.hiredAt() != null) hiredAt.put(e.id(), e.hiredAt());
		Instant now = Instant.now();
		int days = 0, skipped = 0;
		List<DailyAttendance> toSave = new ArrayList<>(), toDelete = new ArrayList<>();
		List<List<AttendanceProvenance.Link>> saveLinks = new ArrayList<>(); // song song với toSave
		for (UUID subject : subjects) {
			Map<LocalDate, UUID> byDay = shiftByDay.getOrDefault(subject, Map.of());
			List<AttendancePunch> own = punchesByEmployee.getOrDefault(subject, List.of());
			for (LocalDate date = from; !date.isAfter(end); date = date.plusDays(1)) {
				if (closed.contains(YearMonth.from(date))) { skipped++; continue; }
				LocalDate hired = hiredAt.get(subject);
				if (hired != null && date.isBefore(hired)) {
					DailyAttendance preHire = existing.get(subject + "|" + date);
					if (preHire != null) toDelete.add(preHire);
					continue;
				}
				UUID shiftId = byDay.get(date);
				DailyCalculator.Shift shift = shiftId == null ? null : shifts.get(shiftId);
				Instant[] window = DailyCalculator.window(date, zone, shift, shifts.get(byDay.get(date.minusDays(1))), shifts.get(byDay.get(date.plusDays(1))));
				List<DailyCalculator.Punch> inWindow = own.stream()
						.filter(p -> !p.getOccurredAt().isBefore(window[0]) && p.getOccurredAt().isBefore(window[1]))
						.map(p -> new DailyCalculator.Punch(p.getOccurredAt(), p.getDirection().equals("IN"))).toList();
				List<AttendanceProvenance.Link> links = new ArrayList<>();
				UUID scheduleId = scheduleIdByDay.getOrDefault(subject, Map.of()).get(date);
				if (scheduleId != null) links.add(new AttendanceProvenance.Link(AttendanceProvenance.ROSTER, scheduleId, null));
				for (AttendancePunch p : own)
					if (!p.getOccurredAt().isBefore(window[0]) && p.getOccurredAt().isBefore(window[1]))
						links.add(new AttendanceProvenance.Link(AttendanceProvenance.PUNCH, p.getId(), null));
				for (AttendanceProvenance.Adjustment a : adjustmentsByEmployee.getOrDefault(subject, List.of()))
					if (!a.at().isBefore(window[0]) && a.at().isBefore(window[1]))
						links.add(new AttendanceProvenance.Link(a.type(), a.id(), a.punchId()));
				UUID explanationId = explained.get(subject + "|" + date);
				if (explanationId != null) links.add(new AttendanceProvenance.Link(AttendanceProvenance.EXPLANATION, explanationId, null));
				String leaveKind = null; int ot = 0, late = 0, early = 0;
				for (LeaveQuery.Approved l : leaves) {
					if (!l.employeeId().equals(subject) || date.isBefore(l.startDate()) || date.isAfter(l.endDate())) continue;
					if (l.id() != null) links.add(new AttendanceProvenance.Link(AttendanceProvenance.LEAVE, l.id(), null));
					if (LEAVE_KINDS.contains(l.kind())) leaveKind = leaveKind == null ? l.kind() : leaveKind;
					else if (l.kind().equals("OVERTIME")) ot += l.requestedMinutes();
					else if (l.kind().equals("LATE")) late += l.requestedMinutes();
					else if (l.kind().equals("EARLY")) early += l.requestedMinutes();
				}
				boolean holiday = holidayDates.contains(date);
				DailyCalculator.DayType type = holiday ? DailyCalculator.DayType.HOLIDAY
						: shift == null ? DailyCalculator.DayType.REST : DailyCalculator.DayType.WORKDAY;
				String key = subject + "|" + date;
				DailyAttendance row = existing.get(key);
				if (shift == null && inWindow.isEmpty() && leaveKind == null) {
					if (row != null) toDelete.add(row);
					continue;
				}
				var result = DailyCalculator.compute(new DailyCalculator.Input(date, zone, type, shift, inWindow, leaveKind,
						ot, late, early, explained.containsKey(key), now));
				if (row == null) row = new DailyAttendance(tenantId, subject, date);
				row.apply(shiftId, type.name(), result);
				toSave.add(row); saveLinks.add(links); days++;
			}
		}
		daily.deleteAll(toDelete);
		// saveAllAndFlush: khóa ngoại của bảng nguồn gốc cần dòng công ngày (mới) đã được ghi trước khi chèn liên kết bằng JDBC.
		daily.saveAllAndFlush(toSave);
		Map<UUID, List<AttendanceProvenance.Link>> linksByDaily = new HashMap<>();
		for (int i = 0; i < toSave.size(); i++) linksByDaily.put(toSave.get(i).getId(), saveLinks.get(i));
		provenance.replace(linksByDaily, AttendanceProvenance.RECORDED);
		publishOvertime(tenantId, toSave, toDelete, now);
		return new RecalculateResult(days, skipped);
	}

	/** Báo tổng OT tháng của từng (nhân viên, tháng) vừa đổi để read model đồ thị biết ai còn hạn mức OT. */
	private void publishOvertime(UUID tenantId, List<DailyAttendance> saved, List<DailyAttendance> deleted, Instant now) {
		Set<String> seen = new HashSet<>();
		for (DailyAttendance d : java.util.stream.Stream.concat(saved.stream(), deleted.stream()).toList()) {
			YearMonth month = YearMonth.from(d.getWorkDate());
			if (!seen.add(d.getEmployeeId() + "|" + month)) continue;
			int minutes = daily.findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(tenantId, d.getEmployeeId(),
					month.atDay(1), month.atEndOfMonth()).stream()
					.mapToInt(x -> x.getOtWeekdayMinutes() + x.getOtRestMinutes() + x.getOtHolidayMinutes()).sum();
			events.publishEvent(new OvertimeMonthChanged(tenantId, d.getEmployeeId(), month.getYear(), month.getMonthValue(), minutes, now));
		}
	}

	/** Tổng hợp công ngày của tháng cho từng nhân viên, dùng khi chốt để đóng băng vào bảng công tháng. */
	@Transactional(readOnly = true)
	Map<UUID, Totals> totals(UUID tenantId, LocalDate from, LocalDate to) {
		Map<UUID, int[]> sums = new HashMap<>();
		Map<UUID, BigDecimal> leaveDays = new HashMap<>();
		for (DailyAttendance d : daily.findByTenantIdAndWorkDateBetween(tenantId, from, to)) {
			int[] s = sums.computeIfAbsent(d.getEmployeeId(), k -> new int[7]);
			s[0] += d.getLateMinutes(); s[1] += d.getEarlyMinutes(); s[2] += d.getNightMinutes(); s[3] += d.getOtWeekdayMinutes();
			s[4] += d.getOtRestMinutes(); s[5] += d.getOtHolidayMinutes(); if (d.getStatus().equals("ABSENT")) s[6]++;
			if (d.getStatus().equals("LEAVE") || d.getStatus().equals("HOLIDAY"))
				leaveDays.merge(d.getEmployeeId(), d.getPaidUnits(), BigDecimal::add);
		}
		Map<UUID, Totals> result = new HashMap<>();
		sums.forEach((id, s) -> result.put(id, new Totals(s[0], s[1], s[2], s[3], s[4], s[5],
				leaveDays.getOrDefault(id, BigDecimal.ZERO), s[6])));
		return result;
	}

	@Transactional
	RecalculateResult recalculateByRequest(UUID tenantId, RecalculateRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		if (request.to().isBefore(request.from()) || request.from().plusDays(MAX_RANGE_DAYS).isBefore(request.to()))
			throw new IllegalArgumentException("Khoảng tính lại tối đa " + MAX_RANGE_DAYS + " ngày");
		if (request.employeeId() != null && !employees.summary(request.employeeId()).tenantId().equals(tenantId))
			throw new org.springframework.security.access.AccessDeniedException("Nhân viên thuộc tenant khác");
		RecalculateResult result = recalculate(tenantId, request.employeeId(), request.from(), request.to(), false);
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_DAILY, request.employeeId() == null ? tenantId : request.employeeId(),
				AuditActions.RECALCULATED, Set.of("from", "to"));
		return result;
	}

	@Transactional(readOnly = true)
	List<DailyView> list(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		access.requireEmployee(AttendancePermissions.ATTENDANCE_READ, tenantId, employeeId, from, to);
		return views(daily.findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(tenantId, employeeId, from, to));
	}

	/** Danh sách bất thường cần xử lý (TS-03); biến mất khi nguyên nhân được giải quyết và công tính lại. */
	@Transactional(readOnly = true)
	List<DailyView> anomalies(UUID tenantId, LocalDate from, LocalDate to) {
		var visible = access.visible(AttendancePermissions.ATTENDANCE_READ, tenantId, from, to);
		return views(daily.findByTenantIdAndWorkDateBetween(tenantId, from, to).stream()
				.filter(d -> visible.contains(d.getEmployeeId()))
				.filter(d -> !d.getAnomalies().isEmpty()).sorted(java.util.Comparator.comparing(DailyAttendance::getWorkDate)).toList());
	}

	private List<DailyView> views(List<DailyAttendance> rows) {
		Map<UUID, EmployeeQuery.Summary> names = new HashMap<>();
		for (EmployeeQuery.Summary s : employees.summaries(rows.stream().map(DailyAttendance::getEmployeeId).collect(java.util.stream.Collectors.toSet())))
			names.put(s.id(), s);
		return rows.stream().map(d -> {
			EmployeeQuery.Summary e = names.get(d.getEmployeeId());
			return new DailyView(d.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(), d.getWorkDate(),
					d.getShiftPatternId(), d.getDayType(), d.getStatus(), d.getWorkCode(), d.getFirstIn(), d.getLastOut(),
					d.getWorkedMinutes(), d.getLateMinutes(), d.getEarlyMinutes(), d.getNightMinutes(), d.getOtWeekdayMinutes(),
					d.getOtRestMinutes(), d.getOtHolidayMinutes(), d.getPaidUnits(), d.getAnomalies());
		}).toList();
	}

	@ApplicationModuleListener
	void punchAccepted(AttendancePunchAccepted event) {
		LocalDate date = event.occurredAt().atZone(zone(event.tenantId())).toLocalDate();
		recalculate(event.tenantId(), event.employeeId(), date.minusDays(1), date.plusDays(1), false);
	}

	@ApplicationModuleListener
	void leaveDecided(LeaveDecided event) {
		if (event.endDate().isAfter(event.startDate().plusDays(366))) return;
		recalculate(event.tenantId(), event.employeeId(), event.startDate(), event.endDate(), false);
	}

	ZoneId zone(UUID tenantId) {
		return ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
	}
}
