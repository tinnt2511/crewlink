package vn.crewlink.employee.internal.dependent;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_WRITE;

@RestController
@RequestMapping("/api/employees/{employeeId}/dependents")
class DependentController {
	private final DependentService service;

	DependentController(DependentService service) { this.service = service; }

	@GetMapping
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	List<DependentResponse> list(@PathVariable UUID employeeId,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate atDate) {
		return service.list(employeeId, atDate);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	DependentResponse get(@PathVariable UUID employeeId, @PathVariable UUID id) {
		return service.get(employeeId, id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	DependentResponse create(@PathVariable UUID employeeId, @Valid @RequestBody DependentRequest request) {
		return service.create(employeeId, request);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	DependentResponse update(@PathVariable UUID employeeId, @PathVariable UUID id,
			@Valid @RequestBody DependentRequest request) {
		return service.update(employeeId, id, request);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	void archive(@PathVariable UUID employeeId, @PathVariable UUID id) {
		service.archive(employeeId, id);
	}
}
