package vn.crewlink.employee.internal.profile;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/employees")
class EmployeeController {

	private final EmployeeService employeeService;

	EmployeeController(EmployeeService employeeService) {
		this.employeeService = employeeService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('EMPLOYEE_READ')")
	List<EmployeeResponse> listEmployees(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) String status) {
		return employeeService.searchEmployees(tenantId, keyword, status);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('EMPLOYEE_READ')")
	EmployeeResponse getEmployee(@PathVariable UUID id) {
		return employeeService.getEmployee(id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('EMPLOYEE_WRITE')")
	EmployeeResponse createEmployee(@Valid @RequestBody CreateEmployeeRequest request) {
		return employeeService.createEmployee(request);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('EMPLOYEE_WRITE')")
	EmployeeResponse updateEmployee(@PathVariable UUID id, @Valid @RequestBody UpdateEmployeeRequest request) {
		return employeeService.updateEmployee(id, request);
	}
}
