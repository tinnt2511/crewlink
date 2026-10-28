package vn.crewlink.attendance.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.SettingService;

@Service
class AttendanceClosureService {
	private final AttendanceMonthClosureRepository closures;
	private final AttendanceMonthLineRepository lines;
	private final AttendancePunchRepository punches;
	private final AttendanceExplanationRepository explanations;
	private final AttendanceMapper mapper;
	private final AttendanceAccess access;
	private final AttendanceMonthGuard guard;
	private final SettingService settings;
	private final AuditTrail audit;
	private final DailyAttendanceService daily;
	private final TimesheetReviewService reviewService;
	private final EmployeeQuery employees;
	AttendanceClosureService(AttendanceMonthClosureRepository closures, AttendanceMonthLineRepository lines,
			AttendancePunchRepository punches, AttendanceExplanationRepository explanations,
			AttendanceMapper mapper, AttendanceAccess access, AttendanceMonthGuard guard,
			SettingService settings, AuditTrail audit, DailyAttendanceService daily, TimesheetReviewService reviewService,
			EmployeeQuery employees) {
		this.closures = closures; this.lines = lines; this.punches = punches;
		this.explanations = explanations; this.mapper = mapper; this.access = access;
		this.guard = guard; this.settings = settings; this.audit = audit;
		this.daily = daily; this.reviewService = reviewService; this.employees = employees;
	}
	@Transactional
	MonthClosureView close(UUID tenantId, CloseMonthRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CLOSE, tenantId);
		YearMonth month = YearMonth.of(request.year(), request.month());
		ZoneId zone = ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
		if (!month.isBefore(YearMonth.now(zone))) throw new IllegalArgumentException("Chỉ chốt tháng đã kết thúc");
		LocalDate first = month.atDay(1), last = month.atEndOfMonth();
		guard.lock(tenantId, first);
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, request.year(), request.month()))
			throw new BusinessConflictException("Tháng công đã chốt");
		if (explanations.existsByTenantIdAndWorkDateBetweenAndStatus(tenantId, first, last, "PENDING"))
			throw new BusinessConflictException("Còn giải trình đang chờ duyệt");
		List<AttendanceExplanation> approved = explanations.findByTenantIdAndWorkDateBetween(tenantId, first, last)
				.stream().filter(e -> e.getStatus().equals("APPROVED")).toList();
		Map<UUID, Set<LocalDate>> excused = new HashMap<>();
		for (AttendanceExplanation explanation : approved)
			excused.computeIfAbsent(explanation.getEmployeeId(), ignored -> new HashSet<>()).add(explanation.getWorkDate());
		Instant from = first.minusDays(1).atStartOfDay(zone).toInstant();
		Instant to = last.plusDays(2).atStartOfDay(zone).toInstant();
		List<AttendancePunch> all = punches.findByTenantIdAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAt(
				tenantId, from, to);
		Map<UUID, List<AttendancePunch>> byEmployee = new HashMap<>();
		for (AttendancePunch punch : all)
			byEmployee.computeIfAbsent(punch.getEmployeeId(), ignored -> new ArrayList<>()).add(punch);
		// Công ngày tính lần cuối ngay trước khi đóng băng để OT/đi muộn/nghỉ phép trong bảng công khớp đơn đã duyệt.
		daily.recalculate(tenantId, null, first, last, true);
		reviewService.requireConfirmedForClosure(tenantId, month);
		Map<UUID, DailyAttendanceService.Totals> totals = daily.totals(tenantId, first, last);
		Set<UUID> employeeIds = new HashSet<>(byEmployee.keySet()); employeeIds.addAll(excused.keySet()); employeeIds.addAll(totals.keySet());
		AttendanceMonthClosure closure = closures.save(new AttendanceMonthClosure(tenantId, request.year(),
				request.month(), access.userId(), (int) all.stream().filter(p -> !p.getOccurredAt().isBefore(first.atStartOfDay(zone).toInstant())
					&& p.getOccurredAt().isBefore(last.plusDays(1).atStartOfDay(zone).toInstant())).count()));
		for (UUID employeeId : employeeIds) {
			List<AttendancePunch> stream = byEmployee.getOrDefault(employeeId, List.of()).stream()
					.sorted(Comparator.comparing(AttendancePunch::getOccurredAt)).toList();
			AttendancePunch open = null;
			Instant lastOut = null;
			LocalDate lastInDay = null;
			int minutes = 0;
			Set<LocalDate> days = new HashSet<>();
			for (AttendancePunch punch : stream) {
				LocalDate day = punch.getOccurredAt().atZone(zone).toLocalDate();
				if (punch.getDirection().equals("IN")) {
					// Lượt Vào trùng: giữ lượt đầu tiên, khớp cách DailyCalculator lấy Vào đầu / Ra cuối.
					if (open == null) open = punch;
				} else if (open == null) {
					if (lastOut != null && day.equals(lastInDay) && punch.getOccurredAt().isAfter(lastOut)) {
						// Lượt Ra trùng: lấy lượt Ra cuối cùng, cộng thêm phần kéo dài.
						long extra = Duration.between(lastOut, punch.getOccurredAt()).toMinutes();
						if (month.equals(YearMonth.from(day))) minutes += (int) extra;
						lastOut = punch.getOccurredAt();
					} else if (month.equals(YearMonth.from(day)) && !excused.getOrDefault(employeeId, Set.of()).contains(day))
						throw missing("Thiếu giờ vào", employeeId, day);
				} else {
					long span = Duration.between(open.getOccurredAt(), punch.getOccurredAt()).toMinutes();
					if (span < 0 || span > 24 * 60) throw new BusinessConflictException("Cặp chấm công quá 24 giờ");
					LocalDate inDay = open.getOccurredAt().atZone(zone).toLocalDate();
					if (month.equals(YearMonth.from(inDay))) { minutes += (int) span; days.add(inDay); }
					lastOut = punch.getOccurredAt(); lastInDay = inDay;
					open = null;
				}
			}
			if (open != null && isInMonth(open.getOccurredAt(), month, zone)
					&& !excused.getOrDefault(employeeId, Set.of()).contains(open.getOccurredAt().atZone(zone).toLocalDate()))
				throw missing("Thiếu giờ ra", employeeId, open.getOccurredAt().atZone(zone).toLocalDate());
			AttendanceMonthLine line = new AttendanceMonthLine(closure.getId(), employeeId, minutes, days.size(),
					excused.getOrDefault(employeeId, Set.of()).size());
			DailyAttendanceService.Totals t = totals.get(employeeId);
			if (t != null) line.aggregate(t);
			lines.save(line);
		}
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_MONTH, closure.getId(), AuditActions.CLOSED,
				Set.of("year", "month", "closedBy", "punchCount"));
		return mapper.toView(closure);
	}
	private BusinessConflictException missing(String what, UUID employeeId, LocalDate day) {
		EmployeeQuery.Summary e = employees.summary(employeeId);
		return new BusinessConflictException(what + ": " + e.code() + " · " + e.fullName() + " ngày " + day.format(DATE));
	}
	private static final java.time.format.DateTimeFormatter DATE = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private boolean isInMonth(Instant instant, YearMonth month, ZoneId zone) {
		return YearMonth.from(instant.atZone(zone)).equals(month);
	}
	@Transactional(readOnly = true)
	List<MonthLineView> lines(UUID tenantId, int year, int month) {
		YearMonth period = YearMonth.of(year, month);
		var visible = access.visible(AttendancePermissions.ATTENDANCE_READ, tenantId, period.atDay(1), period.atEndOfMonth());
		AttendanceMonthClosure closure = closures.findByTenantIdAndYearAndMonth(tenantId, year, month)
				.orElseThrow(() -> new java.util.NoSuchElementException("Tháng công chưa chốt"));
		return lines.findByClosureIdOrderByEmployeeId(closure.getId()).stream()
				.filter(l -> visible.contains(l.getEmployeeId())).map(mapper::toView).toList();
	}
}
