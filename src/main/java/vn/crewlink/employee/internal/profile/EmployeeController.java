package vn.crewlink.employee.internal.profile;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import vn.crewlink.employee.SocialEmployeeProfile;
import vn.crewlink.employee.SocialEmployeeQuery;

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
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_SOCIAL_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_WRITE;

@RestController
@RequestMapping("/api/employees")
class EmployeeController {

	private final EmployeeService employeeService;
	private final SocialEmployeeQuery socialQuery;

	EmployeeController(EmployeeService employeeService, SocialEmployeeQuery socialQuery) {
		this.employeeService = employeeService;
		this.socialQuery = socialQuery;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	List<EmployeeResponse> listEmployees(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String keyword,
			@RequestParam(required = false) String status) {
		return employeeService.searchEmployees(tenantId, keyword, status);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_READ + "')")
	EmployeeResponse getEmployee(@PathVariable UUID id) {
		return employeeService.getEmployee(id);
	}

	@GetMapping("/{id}/social-profile")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_SOCIAL_READ + "')")
	SocialEmployeeProfile getSocialProfile(@PathVariable UUID id) { return socialQuery.get(id); }

	@GetMapping("/{id}/social-visibility")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	SocialVisibilityResponse getSocialVisibility(@PathVariable UUID id) { return employeeService.getSocialVisibility(id); }

	@PutMapping("/{id}/social-visibility")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	SocialVisibilityResponse updateSocialVisibility(@PathVariable UUID id,
			@Valid @RequestBody SocialVisibilityRequest request) {
		return employeeService.updateSocialVisibility(id, request);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	EmployeeResponse createEmployee(@Valid @RequestBody CreateEmployeeRequest request) {
		return employeeService.createEmployee(request);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_WRITE + "')")
	EmployeeResponse updateEmployee(@PathVariable UUID id, @Valid @RequestBody UpdateEmployeeRequest request) {
		return employeeService.updateEmployee(id, request);
	}
}
