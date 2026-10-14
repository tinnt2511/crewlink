package vn.crewlink.attendance.internal;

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

@RestController
@RequestMapping("/api/attendance/tenants/{tenantId}")
class TimesheetReviewController {
	private final TimesheetReviewService service;
	TimesheetReviewController(TimesheetReviewService service) { this.service = service; }
	@GetMapping("/reviews")
	@PreAuthorize("hasAnyAuthority('ATTENDANCE_CONFIRM', 'ATTENDANCE_READ')")
	List<ReviewView> reviews(@PathVariable UUID tenantId, @RequestParam int year, @RequestParam int month) {
		return service.list(tenantId, year, month);
	}
	@GetMapping("/reviews/{orgUnitId}/{year}/{month}/timesheet")
	@PreAuthorize("hasAnyAuthority('ATTENDANCE_CONFIRM', 'ATTENDANCE_READ')")
	List<DailyView> timesheet(@PathVariable UUID tenantId, @PathVariable UUID orgUnitId, @PathVariable int year, @PathVariable int month) {
		return service.timesheet(tenantId, orgUnitId, year, month);
	}
	@PostMapping("/reviews/{orgUnitId}/{year}/{month}/team-confirm")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIRM')")
	ReviewView teamConfirm(@PathVariable UUID tenantId, @PathVariable UUID orgUnitId, @PathVariable int year,
			@PathVariable int month, @Valid @RequestBody(required = false) ConfirmRequest request) {
		return service.teamConfirm(tenantId, orgUnitId, year, month, request);
	}
	@PostMapping("/reviews/{orgUnitId}/{year}/{month}/manager-confirm")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIRM')")
	ReviewView managerConfirm(@PathVariable UUID tenantId, @PathVariable UUID orgUnitId, @PathVariable int year,
			@PathVariable int month, @Valid @RequestBody(required = false) ConfirmRequest request) {
		return service.managerConfirm(tenantId, orgUnitId, year, month, request);
	}
	@PostMapping("/reviews/{orgUnitId}/{year}/{month}/return")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIRM')")
	ReviewView giveBack(@PathVariable UUID tenantId, @PathVariable UUID orgUnitId, @PathVariable int year,
			@PathVariable int month, @Valid @RequestBody ReturnRequest request) {
		return service.giveBack(tenantId, orgUnitId, year, month, request);
	}
	@PostMapping("/disputes")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_PUNCH')")
	DisputeView dispute(@PathVariable UUID tenantId, @Valid @RequestBody DisputeRequest request) {
		return service.dispute(tenantId, request);
	}
	@GetMapping("/disputes")
	@PreAuthorize("hasAnyAuthority('ATTENDANCE_PUNCH', 'ATTENDANCE_READ')")
	List<DisputeView> disputes(@PathVariable UUID tenantId, @RequestParam int year, @RequestParam int month) {
		return service.listDisputes(tenantId, year, month);
	}
	@PostMapping("/disputes/{disputeId}/resolve")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIRM')")
	DisputeView resolve(@PathVariable UUID tenantId, @PathVariable UUID disputeId, @Valid @RequestBody ResolveDisputeRequest request) {
		return service.resolve(tenantId, disputeId, request);
	}
}
