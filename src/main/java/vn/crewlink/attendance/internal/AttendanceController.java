package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_ADJUST;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_CLOSE;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_CONFIGURE;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_PUNCH;
import static vn.crewlink.attendance.AttendancePermissions.ATTENDANCE_READ;

@RestController
@RequestMapping("/api/attendance/tenants/{tenantId}")
class AttendanceController {
	private final ShiftService shifts;
	private final PunchService punches;
	private final ExplanationService explanations;
	private final AttendanceClosureService closures;
	private final DailyAttendanceService daily;
	private final ManualPunchService manual;
	AttendanceController(ShiftService shifts, PunchService punches,
			ExplanationService explanations, AttendanceClosureService closures, DailyAttendanceService daily,
			ManualPunchService manual) {
		this.shifts = shifts; this.punches = punches; this.daily = daily; this.manual = manual;
		this.explanations = explanations; this.closures = closures;
	}
	@PostMapping("/shifts")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ATTENDANCE_CONFIGURE + "')")
	ShiftView addShift(@PathVariable UUID tenantId, @Valid @RequestBody ShiftRequest request) {
		return shifts.addShift(tenantId, request);
	}
	@org.springframework.web.bind.annotation.PutMapping("/shifts/{id}")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_CONFIGURE + "')")
	ShiftView updateShift(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody ShiftRequest request) {
		return shifts.updateShift(tenantId, id, request);
	}
	@org.springframework.web.bind.annotation.PutMapping("/shifts/{id}/active")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_CONFIGURE + "')")
	ShiftView setShiftActive(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody ShiftActiveRequest request) {
		return shifts.setActive(tenantId, id, request.active());
	}
	@GetMapping("/shifts")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_READ + "')")
	List<ShiftView> shifts(@PathVariable UUID tenantId) { return shifts.shifts(tenantId); }
	@PostMapping("/schedules")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ATTENDANCE_CONFIGURE + "')")
	List<ScheduleView> schedule(@PathVariable UUID tenantId, @Valid @RequestBody ScheduleRequest request) {
		return shifts.schedule(tenantId, request);
	}
	@GetMapping("/schedules")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_READ + "')")
	List<ScheduleView> schedules(@PathVariable UUID tenantId, @RequestParam UUID employeeId,
			@RequestParam LocalDate from, @RequestParam LocalDate to) {
		return shifts.list(tenantId, employeeId, from, to);
	}
	@PostMapping("/punches/gps")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ATTENDANCE_PUNCH + "')")
	PunchView gps(@PathVariable UUID tenantId, @Valid @RequestBody GpsPunchRequest request) {
		return punches.gps(tenantId, request);
	}
	/** Chấm công trên web (tự chấm hoặc chấm hộ), không kiểm tra khoảng cách; người thao tác được ghi lại. */
	@PostMapping("/punches/web")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAnyAuthority('" + ATTENDANCE_PUNCH + "', '" + ATTENDANCE_ADJUST + "')")
	PunchView web(@PathVariable UUID tenantId, @Valid @RequestBody WebPunchRequest request) {
		return punches.web(tenantId, request);
	}
	@GetMapping("/punches")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_READ + "')")
	List<PunchView> punches(@PathVariable UUID tenantId, @RequestParam UUID employeeId,
			@RequestParam LocalDate from, @RequestParam LocalDate to) {
		return punches.list(tenantId, employeeId, from, to);
	}
	@PostMapping("/explanations")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ATTENDANCE_PUNCH + "')")
	ExplanationView explain(@PathVariable UUID tenantId, @Valid @RequestBody ExplanationRequest request) {
		return explanations.submit(tenantId, request);
	}
	@GetMapping("/explanations")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_READ + "')")
	List<ExplanationView> explanations(@PathVariable UUID tenantId,
			@RequestParam LocalDate from, @RequestParam LocalDate to) {
		return explanations.list(tenantId, from, to);
	}
	@PostMapping("/month-closures")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ATTENDANCE_CLOSE + "')")
	MonthClosureView close(@PathVariable UUID tenantId, @Valid @RequestBody CloseMonthRequest request) {
		return closures.close(tenantId, request);
	}
	@GetMapping("/month-closures/{year}/{month}/lines")
	@PreAuthorize("hasAuthority('" + ATTENDANCE_READ + "')")
	List<MonthLineView> lines(@PathVariable UUID tenantId, @PathVariable int year, @PathVariable int month) {
		return closures.lines(tenantId, year, month);
	}
	@GetMapping("/daily")
	@PreAuthorize("hasAuthority('ATTENDANCE_READ')")
	List<DailyView> daily(@PathVariable UUID tenantId, @RequestParam UUID employeeId,
			@RequestParam LocalDate from, @RequestParam LocalDate to) {
		return daily.list(tenantId, employeeId, from, to);
	}
	@GetMapping("/anomalies")
	@PreAuthorize("hasAuthority('ATTENDANCE_READ')")
	List<DailyView> anomalies(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		return daily.anomalies(tenantId, from, to);
	}
	@PostMapping("/daily/recalculate")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	RecalculateResult recalculate(@PathVariable UUID tenantId, @Valid @RequestBody RecalculateRequest request) {
		return daily.recalculateByRequest(tenantId, request);
	}
	/** Nhập log tay (AT-08): log mới nguồn MANUAL, bắt buộc lý do, có audit. */
	@PostMapping("/punches/manual")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_ADJUST')")
	PunchView addManual(@PathVariable UUID tenantId, @Valid @RequestBody ManualPunchRequest request) {
		return manual.add(tenantId, request);
	}
	/** Sửa log = hủy log gốc + tạo log mới thay thế trong một transaction. */
	@PostMapping("/punches/{punchId}/correct")
	@PreAuthorize("hasAuthority('ATTENDANCE_ADJUST')")
	PunchView correctPunch(@PathVariable UUID tenantId, @PathVariable UUID punchId, @Valid @RequestBody CorrectPunchRequest request) {
		return manual.correct(tenantId, punchId, request);
	}
	@PostMapping("/punches/{punchId}/void")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('ATTENDANCE_ADJUST')")
	void voidPunch(@PathVariable UUID tenantId, @PathVariable UUID punchId, @Valid @RequestBody VoidPunchRequest request) {
		manual.voidPunch(tenantId, punchId, request);
	}
	@GetMapping("/punch-adjustments")
	@PreAuthorize("hasAuthority('ATTENDANCE_ADJUST')")
	List<AdjustmentView> adjustments(@PathVariable UUID tenantId, @RequestParam(required = false) UUID employeeId,
			@RequestParam LocalDate from, @RequestParam LocalDate to) {
		return manual.history(tenantId, employeeId, from, to);
	}
}
