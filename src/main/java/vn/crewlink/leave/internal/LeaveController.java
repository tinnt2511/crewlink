package vn.crewlink.leave.internal;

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
import static vn.crewlink.leave.LeavePermissions.LEAVE_READ;
import static vn.crewlink.leave.LeavePermissions.LEAVE_REQUEST;

@RestController
@RequestMapping("/api/leave/tenants/{tenantId}")
class LeaveController {
	private final LeaveService service;
	LeaveController(LeaveService service) { this.service = service; }
	@PostMapping("/requests")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + LEAVE_REQUEST + "')")
	LeaveView submit(@PathVariable UUID tenantId, @Valid @RequestBody SubmitLeaveRequest request) {
		return service.submit(tenantId, request);
	}
	@GetMapping("/employees/{employeeId}/requests")
	@PreAuthorize("hasAuthority('" + LEAVE_READ + "')")
	List<LeaveView> list(@PathVariable UUID tenantId, @PathVariable UUID employeeId, @RequestParam int year) {
		return service.list(tenantId, employeeId, year);
	}
	@GetMapping("/employees/{employeeId}/balance")
	@PreAuthorize("hasAuthority('" + LEAVE_READ + "')")
	LeaveBalanceView balance(@PathVariable UUID tenantId, @PathVariable UUID employeeId, @RequestParam int year) {
		return service.balance(tenantId, employeeId, year);
	}
}
