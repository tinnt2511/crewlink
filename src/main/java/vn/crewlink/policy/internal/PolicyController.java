package vn.crewlink.policy.internal;

import java.time.LocalDate;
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
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.policy.PolicyTypes;
import static vn.crewlink.policy.PolicyPermissions.POLICY_CONFIGURE;
import static vn.crewlink.policy.PolicyPermissions.POLICY_READ;

@RestController
@RequestMapping("/api/policy/tenants/{tenantId}")
class PolicyController {
	private final PolicyService service;
	private final PolicyQuery query;
	private final PolicyAccess access;
	private final EmployeeQuery employees;
	PolicyController(PolicyService service, PolicyQuery query, PolicyAccess access, EmployeeQuery employees) {
		this.service = service; this.query = query; this.access = access; this.employees = employees;
	}

	@PostMapping("/policies")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + POLICY_CONFIGURE + "')")
	PolicyView create(@PathVariable UUID tenantId, @Valid @RequestBody PolicyRequest request) { return service.create(tenantId, request); }

	@GetMapping("/policies")
	@PreAuthorize("hasAuthority('" + POLICY_READ + "')")
	List<PolicyView> list(@PathVariable UUID tenantId, @RequestParam(required = false) String type) {
		if (type != null && !PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		return service.list(tenantId, type);
	}

	@GetMapping("/policies/{id}")
	@PreAuthorize("hasAuthority('" + POLICY_READ + "')")
	PolicyView get(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.get(tenantId, id); }

	@PostMapping("/policies/{id}/assignments")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + POLICY_CONFIGURE + "')")
	PolicyView assign(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody AssignmentRequest request) {
		return service.assign(tenantId, id, request);
	}

	@PutMapping("/policies/{id}/assignments/{assignmentId}/end")
	@PreAuthorize("hasAuthority('" + POLICY_CONFIGURE + "')")
	PolicyView end(@PathVariable UUID tenantId, @PathVariable UUID id, @PathVariable UUID assignmentId, @Valid @RequestBody EndAssignmentRequest request) {
		return service.end(tenantId, id, assignmentId, request);
	}

	/** Chính sách cụ thể nhất cho nhân viên tại ngày, tính trực tiếp trên Postgres (nguồn gốc); 404 nếu không có chính sách nào áp dụng. */
	@GetMapping("/resolve")
	@PreAuthorize("hasAuthority('" + POLICY_READ + "')")
	PolicyResolution resolve(@PathVariable UUID tenantId, @RequestParam UUID employeeId, @RequestParam String type, @RequestParam(required = false) LocalDate date) {
		access.requireCompany(POLICY_READ, tenantId);
		if (!PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new org.springframework.security.access.AccessDeniedException("Nhân viên thuộc công ty khác");
		return query.resolve(tenantId, employeeId, type, date == null ? LocalDate.now() : date)
				.orElseThrow(() -> new java.util.NoSuchElementException("Không có chính sách nào áp dụng"));
	}
}
