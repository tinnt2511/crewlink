package vn.crewlink.employee.internal;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** Điều động nhân viên — FR-JOB-01. */
@RestController
class EmployeeAssignmentController {

	private final EmployeeAssignmentService service;

	EmployeeAssignmentController(EmployeeAssignmentService service) {
		this.service = service;
	}

	@PostMapping("/api/employees/{employeeId}/assignments")
	ResponseEntity<EmployeeAssignmentResponse> reassign(@PathVariable UUID employeeId,
			@Valid @RequestBody ReassignEmployeeRequest request) {
		EmployeeAssignment created = service.reassign(employeeId, request);
		return ResponseEntity.status(HttpStatus.CREATED).body(EmployeeAssignmentResponse.from(created));
	}
}
