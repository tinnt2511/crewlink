package vn.crewlink.employee.internal.assignment;

import java.util.UUID;
import java.time.LocalDate;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;

import jakarta.validation.Valid;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_ASSIGNMENT_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_ASSIGNMENT_WRITE;

@RestController
@RequestMapping("/api/employees/{employeeId}/assignments")
class EmployeeAssignmentController {

	private final EmployeeAssignmentService assignmentService;

	EmployeeAssignmentController(EmployeeAssignmentService assignmentService) {
		this.assignmentService = assignmentService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_ASSIGNMENT_WRITE + "')")
	EmployeeAssignmentResponse reassign(@PathVariable UUID employeeId,
			@Valid @RequestBody ReassignEmployeeRequest request) {
		EmployeeAssignment created = assignmentService.reassign(employeeId, request);
		return EmployeeAssignmentResponse.from(created);
	}

	@PutMapping("/{assignmentId}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_ASSIGNMENT_WRITE + "')")
	EmployeeAssignmentResponse correct(@PathVariable UUID employeeId, @PathVariable UUID assignmentId,
			@Valid @RequestBody UpdateEmployeeAssignmentRequest request) {
		return EmployeeAssignmentResponse.from(assignmentService.correct(employeeId, assignmentId, request));
	}

	@PostMapping("/{assignmentId}/cancel")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_ASSIGNMENT_WRITE + "')")
	EmployeeAssignmentResponse cancel(@PathVariable UUID employeeId, @PathVariable UUID assignmentId,
			@Valid @RequestBody CancelEmployeeAssignmentRequest request) {
		return EmployeeAssignmentResponse.from(assignmentService.cancel(employeeId, assignmentId, request));
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + EMPLOYEE_ASSIGNMENT_READ + "')")
	List<EmployeeAssignmentResponse> history(@PathVariable UUID employeeId,
			@RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to) {
		return assignmentService.history(employeeId, from, to);
	}
}
