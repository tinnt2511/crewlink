package vn.crewlink.attendance.internal;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.platform.BusinessConflictException;

@Service
class ShiftService {
	private final ShiftPatternRepository patterns;
	private final ShiftScheduleRepository schedules;
	private final AttendanceMonthClosureRepository closures;
	private final AttendanceMapper mapper;
	private final EmployeeQuery employees;
	private final AttendanceAccess access;
	private final AuditTrail audit;
	private final AttendanceMonthGuard guard;
	private final DailyAttendanceService daily;
	ShiftService(ShiftPatternRepository patterns, ShiftScheduleRepository schedules,
			AttendanceMonthClosureRepository closures, AttendanceMapper mapper, EmployeeQuery employees,
			AttendanceAccess access, AuditTrail audit, AttendanceMonthGuard guard, DailyAttendanceService daily) {
		this.patterns = patterns; this.schedules = schedules; this.closures = closures;
		this.mapper = mapper; this.employees = employees; this.access = access; this.audit = audit; this.guard = guard;
		this.daily = daily;
	}
	@Transactional
	ShiftView addShift(UUID tenantId, ShiftRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		ShiftPattern saved = patterns.save(new ShiftPattern(tenantId, request.code(), request.name(),
				request.mode(), request.shiftStart(), request.shiftEnd(),
				request.breakMinutes() == null ? 0 : request.breakMinutes(),
				request.toleranceMinutes() == null ? 0 : request.toleranceMinutes()));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SHIFT, saved.getId(), AuditActions.CREATED,
				Set.of("code", "name", "mode", "shiftStart", "shiftEnd", "breakMinutes", "toleranceMinutes"));
		return mapper.toView(saved);
	}
	@Transactional
	ShiftView updateShift(UUID tenantId, UUID id, ShiftRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		ShiftPattern shift = patterns.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new java.util.NoSuchElementException("Không tìm thấy mẫu ca"));
		if (!shift.getCode().equals(request.code()) || !shift.getMode().equals(request.mode()))
			throw new IllegalArgumentException("Không được đổi mã hoặc loại của mẫu ca");
		shift.update(request.name(), request.shiftStart(), request.shiftEnd(),
				request.breakMinutes() == null ? 0 : request.breakMinutes(),
				request.toleranceMinutes() == null ? 0 : request.toleranceMinutes());
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SHIFT, id, AuditActions.UPDATED,
				Set.of("name", "shiftStart", "shiftEnd", "breakMinutes", "toleranceMinutes"));
		return mapper.toView(shift);
	}
	@Transactional
	ShiftView setActive(UUID tenantId, UUID id, boolean active) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		ShiftPattern shift = patterns.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy mẫu ca"));
		shift.setActive(active);
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SHIFT, id, AuditActions.UPDATED, Set.of("active"));
		return mapper.toView(shift);
	}
	@Transactional(readOnly = true)
	List<ShiftView> shifts(UUID tenantId) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_READ, tenantId);
		return patterns.findByTenantIdOrderByCode(tenantId).stream().map(mapper::toView).toList();
	}
	@Transactional
	List<ScheduleView> schedule(UUID tenantId, ScheduleRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		if (request.to().isBefore(request.from()) || ChronoUnit.DAYS.between(request.from(), request.to()) > 30)
			throw new IllegalArgumentException("Lịch phân ca tối đa 31 ngày");
		if (!employees.summary(request.employeeId()).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		List<ShiftPattern> cycle = request.shiftPatternIds().stream().map(id -> patterns.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy ca: " + id))).toList();
		if (cycle.stream().anyMatch(shift -> !shift.isActive()))
			throw new BusinessConflictException("Mẫu ca đã ngừng dùng, không xếp lịch mới được");
		if (cycle.size() == 1 && !cycle.getFirst().getMode().equals("FIXED")
				|| cycle.size() > 1 && cycle.stream().anyMatch(shift -> !shift.getMode().equals("ROTATING")))
			throw new IllegalArgumentException("Ca cố định cần một mẫu FIXED; ca xoay cần các mẫu ROTATING");
		List<ScheduleView> created = new ArrayList<>();
		for (int day = 0; day <= ChronoUnit.DAYS.between(request.from(), request.to()); day++) {
			var date = request.from().plusDays(day);
			guard.lock(tenantId, date);
			if (closures.existsByTenantIdAndYearAndMonth(tenantId, date.getYear(), date.getMonthValue()))
				throw new BusinessConflictException("Tháng công đã chốt");
			if (schedules.existsByEmployeeIdAndWorkDate(request.employeeId(), date))
				throw new BusinessConflictException("Nhân viên đã có lịch phân ca ngày " + date);
			var assignment = employees.assignmentAt(request.employeeId(), date);
			ShiftPattern shift = cycle.get(day % cycle.size());
			created.add(mapper.toView(schedules.save(new ShiftSchedule(tenantId, request.employeeId(),
						assignment.workSiteId(), shift.getId(), date))));
		}
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SCHEDULE, request.employeeId(), AuditActions.CREATED, Set.of("workDate", "shiftPatternId"));
		daily.recalculate(tenantId, request.employeeId(), request.from(), request.to(), false);
		return created;
	}
	@Transactional(readOnly = true)
	List<ScheduleView> list(UUID tenantId, UUID employeeId, java.time.LocalDate from, java.time.LocalDate to) {
		access.requireEmployee(AttendancePermissions.ATTENDANCE_READ, tenantId, employeeId, from, to);
		return schedules.findByTenantIdAndEmployeeIdAndWorkDateBetweenOrderByWorkDate(tenantId, employeeId, from, to)
				.stream().map(mapper::toView).toList();
	}
}
