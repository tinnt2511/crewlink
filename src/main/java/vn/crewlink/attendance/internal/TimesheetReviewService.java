package vn.crewlink.attendance.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.AttendanceSettings;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.platform.SettingService;

/**
 * Xác nhận bảng công theo luồng tổ trưởng → quản lý → HR chốt (TS-05). Người xác nhận được xác định theo
 * cây tổ chức (trưởng đơn vị tại cuối kỳ; quản lý là trưởng một đơn vị cấp trên), không theo role cố định,
 * vì ai làm tổ trưởng thay đổi theo điều chuyển. HR có thể xác nhận thay khi nhập lý do (có audit).
 * Mỗi xác nhận gắn hash dữ liệu công; dữ liệu đổi sau xác nhận thì xác nhận cũ mất hiệu lực.
 */
@Service
class TimesheetReviewService {
	private final TimesheetReviewRepository reviews;
	private final TimesheetDisputeRepository disputes;
	private final DailyAttendanceRepository daily;
	private final AttendanceMonthClosureRepository closures;
	private final OrganizationQuery organizations;
	private final EmployeeQuery employees;
	private final SettingService settings;
	private final AttendanceAccess access;
	private final AttendanceMonthGuard guard;
	private final AuditTrail audit;
	private final org.springframework.context.ApplicationEventPublisher events;
	private final NotificationService notifications;
	private final UserDirectory users;
	TimesheetReviewService(TimesheetReviewRepository reviews, TimesheetDisputeRepository disputes,
			DailyAttendanceRepository daily, AttendanceMonthClosureRepository closures, OrganizationQuery organizations,
			EmployeeQuery employees, SettingService settings, AttendanceAccess access, AttendanceMonthGuard guard, AuditTrail audit,
			org.springframework.context.ApplicationEventPublisher events, NotificationService notifications, UserDirectory users) {
		this.reviews = reviews; this.disputes = disputes; this.daily = daily; this.closures = closures;
		this.organizations = organizations; this.employees = employees; this.settings = settings;
		this.access = access; this.guard = guard; this.audit = audit; this.events = events;
		this.notifications = notifications; this.users = users;
	}

	private Optional<UUID> userOfEmployee(UUID employeeId) {
		if (employeeId == null) return Optional.empty();
		return Optional.ofNullable(users.usersOfEmployees(List.of(employeeId)).get(employeeId));
	}

	private void notifyUser(UUID tenantId, UUID userId, String template, Map<String, String> params, String idempotency) {
		if (userId == null) return;
		notifications.notify(new NotificationCommand(
				tenantId, userId, template, params, Map.of("path", "/attendance"), null, idempotency, null));
	}

	private void notifyEmployee(UUID tenantId, UUID employeeId, String template, Map<String, String> params, String idempotency) {
		userOfEmployee(employeeId).ifPresent(userId -> notifyUser(tenantId, userId, template, params, idempotency));
	}

	private record Authority(boolean head, boolean ancestorHead, boolean hr) {}

	private Authority authority(UUID tenantId, UUID unitId, LocalDate date) {
		if (!organizations.tenantOfUnit(unitId).equals(tenantId)) throw new NoSuchElementException("Không tìm thấy đơn vị trong công ty");
		boolean hr = access.isCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		UUID me = access.optionalEmployeeId(AttendancePermissions.ATTENDANCE_CONFIRM).orElse(null);
		boolean head = false, ancestor = false;
		if (me != null) {
			head = organizations.headAt(unitId, date).filter(me::equals).isPresent();
			UUID current = unitId;
			for (int depth = 0; depth < 20 && !ancestor; depth++) {
				var parent = organizations.parentAt(current, date);
				if (parent.isEmpty()) break;
				current = parent.get();
				ancestor = organizations.headAt(current, date).filter(me::equals).isPresent();
			}
		}
		return new Authority(head, ancestor, hr);
	}

	private ZoneId zone(UUID tenantId) { return ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE)); }

	/** Điều động giao tháng nhóm theo đơn vị, và dòng công ngày thuộc từng đơn vị đúng khoảng điều động. */
	private Map<UUID, List<DailyAttendance>> rowsByUnit(UUID tenantId, YearMonth month) {
		LocalDate first = month.atDay(1), last = month.atEndOfMonth();
		Map<UUID, List<EmployeeQuery.Placement>> placements = new HashMap<>();
		for (EmployeeQuery.Placement p : employees.placements(tenantId, first, last))
			placements.computeIfAbsent(p.employeeId(), k -> new ArrayList<>()).add(p);
		Map<UUID, List<DailyAttendance>> result = new HashMap<>();
		for (DailyAttendance row : daily.findByTenantIdAndWorkDateBetween(tenantId, first, last))
			for (EmployeeQuery.Placement p : placements.getOrDefault(row.getEmployeeId(), List.of()))
				if (!row.getWorkDate().isBefore(p.effectiveFrom()) && (p.effectiveTo() == null || row.getWorkDate().isBefore(p.effectiveTo())))
					result.computeIfAbsent(p.orgUnitId(), k -> new ArrayList<>()).add(row);
		return result;
	}

	/** Số công được chuẩn hóa vì cùng giá trị có thể là 1 (vừa tính) hoặc 1.00 (đọc từ DB). */
	private static String hash(List<DailyAttendance> rows) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			rows.stream().sorted(Comparator.comparing(DailyAttendance::getEmployeeId).thenComparing(DailyAttendance::getWorkDate)).forEach(r ->
				digest.update((r.getEmployeeId() + "|" + r.getWorkDate() + "|" + r.getStatus() + "|" + r.getWorkCode() + "|"
						+ r.getWorkedMinutes() + "|" + r.getLateMinutes() + "|" + r.getEarlyMinutes() + "|" + r.getNightMinutes() + "|"
						+ r.getOtWeekdayMinutes() + "|" + r.getOtRestMinutes() + "|" + r.getOtHolidayMinutes() + "|"
						+ r.getPaidUnits().stripTrailingZeros().toPlainString() + "|" + r.getAnomalies() + "\n").getBytes(StandardCharsets.UTF_8)));
			return HexFormat.of().formatHex(digest.digest());
		} catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}

	private TimesheetReview review(UUID tenantId, UUID unitId, YearMonth month) {
		return reviews.findByTenantIdAndOrgUnitIdAndYearAndMonth(tenantId, unitId, month.getYear(), month.getMonthValue())
				.orElseGet(() -> reviews.save(new TimesheetReview(tenantId, unitId, month.getYear(), month.getMonthValue())));
	}

	private void requireOpenEndedMonth(UUID tenantId, YearMonth month) {
		if (!month.isBefore(YearMonth.now(zone(tenantId)))) throw new BusinessConflictException("Chỉ xác nhận tháng đã kết thúc");
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, month.getYear(), month.getMonthValue()))
			throw new BusinessConflictException("Tháng công đã chốt");
	}

	@Transactional(readOnly = true)
	List<ReviewView> list(UUID tenantId, int year, int month) {
		YearMonth ym = YearMonth.of(year, month);
		boolean company = access.isCompany(AttendancePermissions.ATTENDANCE_READ, tenantId);
		LocalDate end = ym.atEndOfMonth();
		Map<UUID, List<DailyAttendance>> byUnit = rowsByUnit(tenantId, ym);
		Map<UUID, TimesheetReview> existing = new HashMap<>();
		reviews.findByTenantIdAndYearAndMonth(tenantId, year, month).forEach(r -> existing.put(r.getOrgUnitId(), r));
		var disputeRows = disputes.findByTenantIdAndWorkDateBetweenOrderByWorkDate(tenantId, ym.atDay(1), end);
		List<ReviewView> result = new ArrayList<>();
		for (var entry : byUnit.entrySet()) {
			Authority a = authority(tenantId, entry.getKey(), end);
			if (!company && !a.head() && !a.ancestorHead() && !a.hr()) continue;
			TimesheetReview r = existing.get(entry.getKey());
			List<DailyAttendance> rows = entry.getValue();
			int members = (int) rows.stream().map(DailyAttendance::getEmployeeId).distinct().count();
			int anomalies = (int) rows.stream().filter(x -> !x.getAnomalies().isEmpty()).count();
			int open = (int) disputeRows.stream().filter(d -> d.getOrgUnitId().equals(entry.getKey()) && d.getStatus().equals("OPEN")).count();
			String status = r == null ? "PENDING_TEAM" : r.getStatus();
			result.add(new ReviewView(entry.getKey(), organizations.unitNameAt(entry.getKey(), end), year, month, status, members,
					anomalies, open, r == null ? null : r.getTeamConfirmedAt(), r == null ? null : r.getManagerConfirmedAt(),
					r == null ? null : r.getDisputeUntil(), r == null ? null : r.getReturnReason(),
					status.equals("PENDING_TEAM") && (a.head() || a.hr()), status.equals("TEAM_CONFIRMED") && (a.ancestorHead() || a.hr())));
		}
		result.sort(Comparator.comparing(ReviewView::orgUnitName, Comparator.nullsLast(Comparator.naturalOrder())));
		return result;
	}

	/** Bảng công chi tiết của đơn vị để người xác nhận rà soát. */
	@Transactional(readOnly = true)
	List<DailyView> timesheet(UUID tenantId, UUID unitId, int year, int month) {
		YearMonth ym = YearMonth.of(year, month);
		Authority a = authority(tenantId, unitId, ym.atEndOfMonth());
		if (!a.head() && !a.ancestorHead() && !access.isCompany(AttendancePermissions.ATTENDANCE_READ, tenantId))
			throw new AccessDeniedException("Không được xem bảng công đơn vị này");
		List<DailyAttendance> rows = rowsByUnit(tenantId, ym).getOrDefault(unitId, List.of());
		Map<UUID, EmployeeQuery.Summary> names = new HashMap<>();
		for (EmployeeQuery.Summary s : employees.summaries(new TreeSet<>(rows.stream().map(DailyAttendance::getEmployeeId).toList()))) names.put(s.id(), s);
		return rows.stream().sorted(Comparator.comparing(DailyAttendance::getWorkDate).thenComparing(DailyAttendance::getEmployeeId)).map(d -> {
			EmployeeQuery.Summary e = names.get(d.getEmployeeId());
			return new DailyView(d.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(), d.getWorkDate(),
					d.getShiftPatternId(), d.getDayType(), d.getStatus(), d.getWorkCode(), d.getFirstIn(), d.getLastOut(),
					d.getWorkedMinutes(), d.getLateMinutes(), d.getEarlyMinutes(), d.getNightMinutes(), d.getOtWeekdayMinutes(),
					d.getOtRestMinutes(), d.getOtHolidayMinutes(), d.getPaidUnits(), d.getAnomalies());
		}).toList();
	}

	@Transactional
	ReviewView teamConfirm(UUID tenantId, UUID unitId, int year, int month, ConfirmRequest request) {
		YearMonth ym = YearMonth.of(year, month);
		Authority a = authority(tenantId, unitId, ym.atEndOfMonth());
		String onBehalf = onBehalf(a.head(), a.hr(), request);
		guard.lock(tenantId, ym.atDay(1));
		requireOpenEndedMonth(tenantId, ym);
		TimesheetReview r = review(tenantId, unitId, ym);
		if (!r.getStatus().equals("PENDING_TEAM")) throw new BusinessConflictException("Đơn vị đã được tổ trưởng xác nhận");
		List<DailyAttendance> rows = rowsByUnit(tenantId, ym).getOrDefault(unitId, List.of());
		if (rows.isEmpty()) throw new BusinessConflictException("Đơn vị không có công ngày trong tháng");
		long anomalies = rows.stream().filter(x -> !x.getAnomalies().isEmpty()).count();
		if (anomalies > 0) throw new BusinessConflictException("Còn " + anomalies + " ngày công bất thường chưa xử lý");
		if (disputes.existsByTenantIdAndOrgUnitIdAndWorkDateBetweenAndStatus(tenantId, unitId, ym.atDay(1), ym.atEndOfMonth(), "OPEN"))
			throw new BusinessConflictException("Còn khiếu nại công chưa giải quyết");
		int hours = Math.max(0, settings.getTenantSetting(tenantId, AttendanceSettings.DISPUTE_HOURS));
		r.teamConfirm(access.userId(), onBehalf, hash(rows), Instant.now().plusSeconds(hours * 3600L));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_REVIEW, r.getId(), AuditActions.TEAM_CONFIRMED, Set.of("orgUnitId", "year", "month", "onBehalfReason"));
		events.publishEvent(new vn.crewlink.attendance.TimesheetReviewChanged(tenantId, unitId, year, month, "TEAM_CONFIRMED", r.getDisputeUntil(), Instant.now()));
		LocalDate end = ym.atEndOfMonth();
		String period = String.format("%02d/%d", month, year);
		String unitName = organizations.unitNameAt(unitId, end) != null ? organizations.unitNameAt(unitId, end) : unitId.toString();
		organizations.parentAt(unitId, end).flatMap(parent -> organizations.headAt(parent, end))
				.ifPresent(headEmployeeId -> notifyEmployee(tenantId, headEmployeeId, "TIMESHEET_AWAITING_MANAGER",
						Map.of("orgUnitName", unitName, "period", period),
						"timesheet:await-manager:" + r.getId()));
		return view(tenantId, unitId, ym);
	}

	@Transactional
	ReviewView managerConfirm(UUID tenantId, UUID unitId, int year, int month, ConfirmRequest request) {
		YearMonth ym = YearMonth.of(year, month);
		Authority a = authority(tenantId, unitId, ym.atEndOfMonth());
		String onBehalf = onBehalf(a.ancestorHead(), a.hr(), request);
		guard.lock(tenantId, ym.atDay(1));
		requireOpenEndedMonth(tenantId, ym);
		TimesheetReview r = review(tenantId, unitId, ym);
		if (!r.getStatus().equals("TEAM_CONFIRMED")) throw new BusinessConflictException("Cần tổ trưởng xác nhận trước");
		// Tách nhiệm vụ: người xác nhận cấp 2 không được là người đã xác nhận cấp 1.
		if (access.userId().equals(r.getTeamConfirmedBy())) throw new BusinessConflictException("Người xác nhận cấp quản lý phải khác tổ trưởng đã xác nhận");
		if (r.getDisputeUntil() != null && Instant.now().isBefore(r.getDisputeUntil()))
			throw new BusinessConflictException("Đang trong thời hạn khiếu nại của nhân viên");
		if (disputes.existsByTenantIdAndOrgUnitIdAndWorkDateBetweenAndStatus(tenantId, unitId, ym.atDay(1), ym.atEndOfMonth(), "OPEN"))
			throw new BusinessConflictException("Còn khiếu nại công chưa giải quyết");
		if (!hash(rowsByUnit(tenantId, ym).getOrDefault(unitId, List.of())).equals(r.getDataHash()))
			throw new BusinessConflictException("Công đã thay đổi sau khi tổ trưởng xác nhận; trả về để xác nhận lại");
		r.managerConfirm(access.userId(), onBehalf);
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_REVIEW, r.getId(), AuditActions.MANAGER_CONFIRMED, Set.of("orgUnitId", "year", "month", "onBehalfReason"));
		events.publishEvent(new vn.crewlink.attendance.TimesheetReviewChanged(tenantId, unitId, year, month, "MANAGER_CONFIRMED", null, Instant.now()));
		return view(tenantId, unitId, ym);
	}

	@Transactional
	ReviewView giveBack(UUID tenantId, UUID unitId, int year, int month, ReturnRequest request) {
		YearMonth ym = YearMonth.of(year, month);
		Authority a = authority(tenantId, unitId, ym.atEndOfMonth());
		if (!a.head() && !a.ancestorHead() && !a.hr()) throw new AccessDeniedException("Không có quyền trả bảng công đơn vị này");
		guard.lock(tenantId, ym.atDay(1));
		requireOpenEndedMonth(tenantId, ym);
		TimesheetReview r = review(tenantId, unitId, ym);
		if (r.getStatus().equals("PENDING_TEAM")) throw new BusinessConflictException("Đơn vị chưa có xác nhận để trả về");
		r.reopen(access.userId(), request.reason());
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_REVIEW, r.getId(), AuditActions.RETURNED, Set.of("orgUnitId", "year", "month", "returnReason"));
		events.publishEvent(new vn.crewlink.attendance.TimesheetReviewChanged(tenantId, unitId, year, month, "RETURNED", null, Instant.now()));
		LocalDate end = ym.atEndOfMonth();
		String period = String.format("%02d/%d", month, year);
		String unitName = organizations.unitNameAt(unitId, end) != null ? organizations.unitNameAt(unitId, end) : unitId.toString();
		String reason = request.reason() == null || request.reason().isBlank() ? "—" : request.reason().trim();
		organizations.headAt(unitId, end).ifPresent(headEmployeeId -> notifyEmployee(tenantId, headEmployeeId, "TIMESHEET_RETURNED",
				Map.of("orgUnitName", unitName, "period", period, "reason", reason),
				"timesheet:returned:" + r.getId()));
		return view(tenantId, unitId, ym);
	}

	private String onBehalf(boolean legitimate, boolean hr, ConfirmRequest request) {
		if (legitimate) return null;
		if (!hr) throw new AccessDeniedException("Chỉ trưởng đơn vị tương ứng hoặc HR được xác nhận");
		if (request == null || request.onBehalfReason() == null || request.onBehalfReason().isBlank())
			throw new IllegalArgumentException("HR xác nhận thay phải nhập lý do");
		return request.onBehalfReason().trim();
	}

	private ReviewView view(UUID tenantId, UUID unitId, YearMonth ym) {
		return list(tenantId, ym.getYear(), ym.getMonthValue()).stream().filter(v -> v.orgUnitId().equals(unitId)).findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy đơn vị"));
	}

	@Transactional
	DisputeView dispute(UUID tenantId, DisputeRequest request) {
		UUID employeeId = access.employeeId(AttendancePermissions.ATTENDANCE_PUNCH);
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		LocalDate date = request.workDate();
		YearMonth ym = YearMonth.from(date);
		if (date.isAfter(LocalDate.now(zone(tenantId)))) throw new IllegalArgumentException("Không khiếu nại ngày chưa tới");
		guard.lock(tenantId, ym.atDay(1));
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, ym.getYear(), ym.getMonthValue())) throw new BusinessConflictException("Tháng công đã chốt");
		UUID unitId = employees.assignmentAt(employeeId, date).orgUnitId();
		var review = reviews.findByTenantIdAndOrgUnitIdAndYearAndMonth(tenantId, unitId, ym.getYear(), ym.getMonthValue());
		if (review.isPresent()) {
			if (review.get().getStatus().equals("MANAGER_CONFIRMED")) throw new BusinessConflictException("Bảng công đã được quản lý xác nhận");
			if (review.get().getDisputeUntil() != null && Instant.now().isAfter(review.get().getDisputeUntil()))
				throw new BusinessConflictException("Đã hết thời hạn khiếu nại");
		}
		TimesheetDispute saved = disputes.save(new TimesheetDispute(tenantId, unitId, employeeId, date, request.reason()));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_DISPUTE, saved.getId(), AuditActions.SUBMITTED, Set.of("workDate", "reason"));
		events.publishEvent(new vn.crewlink.attendance.TimesheetDisputeChanged(tenantId, saved.getId(), unitId, employeeId, date, "SUBMITTED", Instant.now()));
		EmployeeQuery.Summary employee = employees.summary(employeeId);
		String code = employee.code() != null ? employee.code() : employeeId.toString();
		organizations.headAt(unitId, date).ifPresent(headEmployeeId -> notifyEmployee(tenantId, headEmployeeId, "DISPUTE_SUBMITTED",
				Map.of("workDate", date.toString(), "employeeCode", code),
				"dispute:submitted:" + saved.getId()));
		return view(saved, employee);
	}

	@Transactional
	DisputeView resolve(UUID tenantId, UUID disputeId, ResolveDisputeRequest request) {
		TimesheetDispute d = disputes.findByIdAndTenantId(disputeId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy khiếu nại"));
		Authority a = authority(tenantId, d.getOrgUnitId(), d.getWorkDate());
		if (!a.head() && !a.ancestorHead() && !a.hr()) throw new AccessDeniedException("Không có quyền xử lý khiếu nại này");
		if (!d.getStatus().equals("OPEN")) throw new BusinessConflictException("Khiếu nại đã được xử lý");
		YearMonth ym = YearMonth.from(d.getWorkDate());
		guard.lock(tenantId, ym.atDay(1));
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, ym.getYear(), ym.getMonthValue())) throw new BusinessConflictException("Tháng công đã chốt");
		d.resolve(request.outcome(), request.note(), access.userId());
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_DISPUTE, d.getId(), request.outcome(), Set.of("status", "resolutionNote"));
		events.publishEvent(new vn.crewlink.attendance.TimesheetDisputeChanged(tenantId, d.getId(), d.getOrgUnitId(), d.getEmployeeId(),
				d.getWorkDate(), request.outcome(), Instant.now()));
		// Khiếu nại được chấp nhận nghĩa là công cần sửa: xác nhận đã có phải làm lại sau khi HR chỉnh dữ liệu.
		if (request.outcome().equals("ACCEPTED"))
			reviews.findByTenantIdAndOrgUnitIdAndYearAndMonth(tenantId, d.getOrgUnitId(), ym.getYear(), ym.getMonthValue())
					.filter(r -> !r.getStatus().equals("PENDING_TEAM")).ifPresent(r -> r.reopen(access.userId(), "Khiếu nại công được chấp nhận"));
		notifyEmployee(tenantId, d.getEmployeeId(), "DISPUTE_RESOLVED",
				Map.of("workDate", d.getWorkDate().toString(), "outcome", request.outcome()),
				"dispute:resolved:" + d.getId() + ":" + request.outcome());
		return view(d, employees.summary(d.getEmployeeId()));
	}

	@Transactional(readOnly = true)
	List<DisputeView> listDisputes(UUID tenantId, int year, int month) {
		YearMonth ym = YearMonth.of(year, month);
		boolean company = access.isCompany(AttendancePermissions.ATTENDANCE_READ, tenantId);
		UUID me = access.optionalEmployeeId(AttendancePermissions.ATTENDANCE_PUNCH).orElse(null);
		List<TimesheetDispute> rows = disputes.findByTenantIdAndWorkDateBetweenOrderByWorkDate(tenantId, ym.atDay(1), ym.atEndOfMonth()).stream()
				.filter(d -> company || d.getEmployeeId().equals(me) || authority(tenantId, d.getOrgUnitId(), d.getWorkDate()).head()
						|| authority(tenantId, d.getOrgUnitId(), d.getWorkDate()).ancestorHead()).toList();
		Map<UUID, EmployeeQuery.Summary> names = new HashMap<>();
		for (EmployeeQuery.Summary s : employees.summaries(rows.stream().map(TimesheetDispute::getEmployeeId).collect(java.util.stream.Collectors.toSet()))) names.put(s.id(), s);
		return rows.stream().map(d -> view(d, names.get(d.getEmployeeId()))).toList();
	}

	private DisputeView view(TimesheetDispute d, EmployeeQuery.Summary e) {
		return new DisputeView(d.getId(), d.getOrgUnitId(), d.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(),
				d.getWorkDate(), d.getReason(), d.getStatus(), d.getResolutionNote(), d.getResolvedAt());
	}

	/** HR chỉ chốt tháng khi mọi đơn vị có công đã qua đủ hai cấp và dữ liệu không đổi (khi tenant bật bắt buộc). */
	void requireConfirmedForClosure(UUID tenantId, YearMonth ym) {
		if (!Boolean.TRUE.equals(settings.getTenantSetting(tenantId, AttendanceSettings.CONFIRMATION_REQUIRED))) return;
		Map<UUID, TimesheetReview> existing = new HashMap<>();
		reviews.findByTenantIdAndYearAndMonth(tenantId, ym.getYear(), ym.getMonthValue()).forEach(r -> existing.put(r.getOrgUnitId(), r));
		List<UUID> missing = new ArrayList<>();
		for (var entry : rowsByUnit(tenantId, ym).entrySet()) {
			TimesheetReview r = existing.get(entry.getKey());
						if (r == null || !r.getStatus().equals("MANAGER_CONFIRMED") || !hash(entry.getValue()).equals(r.getDataHash())) missing.add(entry.getKey());
		}
		if (!missing.isEmpty()) throw new BusinessConflictException(missing.size() + " đơn vị chưa được xác nhận đủ hai cấp hoặc công đã đổi sau xác nhận");
	}
}
