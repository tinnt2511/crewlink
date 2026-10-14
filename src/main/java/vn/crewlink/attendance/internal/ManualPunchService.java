package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.attendance.AttendancePunchAccepted;
import vn.crewlink.attendance.AttendancePunchAdjusted;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.SettingService;

/**
 * HR nhập/sửa/hủy log chấm công (AT-08). Tuân thủ nguyên tắc log thô bất biến: không UPDATE/DELETE log gốc —
 * nhập tay là log mới nguồn MANUAL, hủy là một bản ghi {@link PunchVoid}, sửa = hủy + nhập mới trong một transaction.
 * Luôn bắt buộc lý do, ghi audit, bị chặn khi tháng đã chốt, và tính lại công ngày ngay lập tức.
 */
@Service
class ManualPunchService {
	/** Giới hạn lùi để chặn nhập nhầm năm; log quá cũ thực tế cũng đã nằm trong tháng đã chốt. */
	private static final int MAX_BACKDATE_DAYS = 366;
	private final AttendancePunchRepository punches;
	private final ManualPunchEntryRepository manualEntries;
	private final PunchVoidRepository voids;
	private final AttendanceMonthClosureRepository closures;
	private final AttendanceMapper mapper;
	private final AttendanceAccess access;
	private final AttendanceMonthGuard guard;
	private final EmployeeQuery employees;
	private final DailyAttendanceService daily;
	private final SettingService settings;
	private final AuditTrail audit;
	private final ApplicationEventPublisher events;
	private final JdbcTemplate jdbc;
	ManualPunchService(AttendancePunchRepository punches, ManualPunchEntryRepository manualEntries, PunchVoidRepository voids,
			AttendanceMonthClosureRepository closures, AttendanceMapper mapper, AttendanceAccess access, AttendanceMonthGuard guard,
			EmployeeQuery employees, DailyAttendanceService daily, SettingService settings, AuditTrail audit,
			ApplicationEventPublisher events, JdbcTemplate jdbc) {
		this.punches = punches; this.manualEntries = manualEntries; this.voids = voids; this.closures = closures;
		this.mapper = mapper; this.access = access; this.guard = guard; this.employees = employees; this.daily = daily;
		this.settings = settings; this.audit = audit; this.events = events; this.jdbc = jdbc;
	}

	@Transactional
	PunchView add(UUID tenantId, ManualPunchRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		AttendancePunch saved = insert(tenantId, request.employeeId(), request.direction(), request.occurredAt(), request.reason(), null);
		finish(tenantId, request.employeeId(), request.occurredAt(), "ADDED");
		return mapper.toView(saved);
	}

	@Transactional
	PunchView correct(UUID tenantId, UUID punchId, CorrectPunchRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		AttendancePunch original = find(tenantId, punchId);
		requireEditableMonth(tenantId, original.getOccurredAt());
		voidInternal(tenantId, original, request.reason());
		AttendancePunch replacement = insert(tenantId, original.getEmployeeId(),
				request.direction() == null ? original.getDirection() : request.direction(), request.occurredAt(), request.reason(), original.getId());
		finish(tenantId, original.getEmployeeId(), original.getOccurredAt(), "CORRECTED");
		finish(tenantId, original.getEmployeeId(), request.occurredAt(), "CORRECTED");
		return mapper.toView(replacement);
	}

	@Transactional
	void voidPunch(UUID tenantId, UUID punchId, VoidPunchRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		AttendancePunch punch = find(tenantId, punchId);
		requireEditableMonth(tenantId, punch.getOccurredAt());
		voidInternal(tenantId, punch, request.reason());
		finish(tenantId, punch.getEmployeeId(), punch.getOccurredAt(), "VOIDED");
	}

	/** Lịch sử điều chỉnh (nhập tay + hủy) để HR/kiểm toán rà soát; lọc theo nhân viên và khoảng ngày của log. */
	@Transactional(readOnly = true)
	List<AdjustmentView> history(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_ADJUST, tenantId);
		ZoneId zone = zone(tenantId);
		Instant start = from.atStartOfDay(zone).toInstant(), end = to.plusDays(1).atStartOfDay(zone).toInstant();
		String filter = employeeId == null ? "" : " AND p.employee_id = ?";
		Object[] args = employeeId == null ? new Object[] { tenantId, java.sql.Timestamp.from(start), java.sql.Timestamp.from(end) }
				: new Object[] { tenantId, java.sql.Timestamp.from(start), java.sql.Timestamp.from(end), employeeId };
		List<AdjustmentView> manual = jdbc.query("SELECT e.punch_id, e.replaces_punch_id, p.employee_id, p.direction, p.occurred_at, e.reason, e.created_by, e.created_at "
				+ "FROM attendance_manual_entries e JOIN attendance_punches p ON p.id = e.punch_id WHERE e.tenant_id = ? AND p.occurred_at >= ? AND p.occurred_at < ?" + filter,
				(rs, n) -> new AdjustmentView("MANUAL", rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4),
						rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getObject(7, UUID.class), rs.getTimestamp(8).toInstant()), args);
		List<AdjustmentView> voided = jdbc.query("SELECT v.punch_id, NULL::uuid, p.employee_id, p.direction, p.occurred_at, v.reason, v.voided_by, v.created_at "
				+ "FROM attendance_punch_voids v JOIN attendance_punches p ON p.id = v.punch_id WHERE v.tenant_id = ? AND p.occurred_at >= ? AND p.occurred_at < ?" + filter,
				(rs, n) -> new AdjustmentView("VOID", rs.getObject(1, UUID.class), null, rs.getObject(3, UUID.class), rs.getString(4),
						rs.getTimestamp(5).toInstant(), rs.getString(6), rs.getObject(7, UUID.class), rs.getTimestamp(8).toInstant()), args);
		return java.util.stream.Stream.concat(manual.stream(), voided.stream())
				.sorted(java.util.Comparator.comparing(AdjustmentView::at).reversed()).toList();
	}

	private AttendancePunch insert(UUID tenantId, UUID employeeId, String direction, Instant occurredAt, String reason, UUID replaces) {
		var employee = employees.summary(employeeId);
		if (!employee.tenantId().equals(tenantId)) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
		if (!employee.status().equals("ACTIVE")) throw new BusinessConflictException("Nhân viên không hoạt động");
		Instant now = Instant.now();
		if (occurredAt.isAfter(now.plusSeconds(300))) throw new IllegalArgumentException("Thời điểm chấm công không được ở tương lai");
		if (occurredAt.isBefore(now.minus(java.time.Duration.ofDays(MAX_BACKDATE_DAYS)))) throw new IllegalArgumentException("Thời điểm chấm công quá cũ");
		LocalDate date = occurredAt.atZone(zone(tenantId)).toLocalDate();
		if (employee.hiredAt() != null && date.isBefore(employee.hiredAt())) throw new IllegalArgumentException("Thời điểm trước ngày vào làm");
		requireEditableMonth(tenantId, occurredAt);
		UUID site = null;
		try { site = employees.assignmentAt(employeeId, date).workSiteId(); } catch (NoSuchElementException ignored) { /* chưa có điều động: để trống công trình */ }
		UUID user = access.userId();
		AttendancePunch saved = punches.save(new AttendancePunch(tenantId, employeeId, site, "MANUAL", direction,
				"manual-" + UUID.randomUUID(), occurredAt, null, null, user));
		manualEntries.save(new ManualPunchEntry(tenantId, saved.getId(), replaces, reason.trim(), user));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_PUNCH, saved.getId(), AuditActions.MANUAL_CREATED, Set.of("employeeId", "direction", "occurredAt", "reason", "replacesPunchId"));
		events.publishEvent(new AttendancePunchAccepted(tenantId, saved.getId(), employeeId, occurredAt));
		return saved;
	}

	private void voidInternal(UUID tenantId, AttendancePunch punch, String reason) {
		if (voids.existsByPunchId(punch.getId())) throw new BusinessConflictException("Log đã bị hủy trước đó");
		voids.save(new PunchVoid(tenantId, punch.getId(), reason.trim(), access.userId()));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_PUNCH, punch.getId(), AuditActions.VOIDED, Set.of("reason"));
	}

	private AttendancePunch find(UUID tenantId, UUID punchId) {
		return punches.findByIdAndTenantId(punchId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy log chấm công"));
	}

	/** Khóa advisory theo tháng rồi kiểm chốt, cùng cách PunchService để không ghi chen vào lúc đang chốt. */
	private void requireEditableMonth(UUID tenantId, Instant at) {
		LocalDate date = at.atZone(zone(tenantId)).toLocalDate();
		guard.lock(tenantId, date);
		if (closures.existsByTenantIdAndYearAndMonth(tenantId, date.getYear(), date.getMonthValue()))
			throw new BusinessConflictException("Tháng công đã chốt");
	}

	private void finish(UUID tenantId, UUID employeeId, Instant at, String action) {
		LocalDate date = at.atZone(zone(tenantId)).toLocalDate();
		daily.recalculate(tenantId, employeeId, date.minusDays(1), date.plusDays(1), false);
		events.publishEvent(new AttendancePunchAdjusted(tenantId, employeeId, date, action, Instant.now()));
	}

	private ZoneId zone(UUID tenantId) { return ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE)); }
}
