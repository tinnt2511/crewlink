package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_DELEGATE;

@RestController
@RequestMapping("/api/workflow/tenants/{tenantId}/delegations")
class DelegationController {
	private final DelegationService service;
	private final WorkflowTenantResolver tenants;
	DelegationController(DelegationService service, WorkflowTenantResolver tenants) { this.service = service; this.tenants = tenants; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + WORKFLOW_DELEGATE + "')")
	List<DelegationResponse> mine(@PathVariable String tenantId) { return service.mine(tenants.resolve(tenantId)); }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + WORKFLOW_DELEGATE + "')")
	DelegationResponse create(@PathVariable String tenantId, @Valid @RequestBody DelegationRequest request) {
		return service.create(tenants.resolve(tenantId), request);
	}
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + WORKFLOW_DELEGATE + "')")
	void revoke(@PathVariable String tenantId, @PathVariable UUID id) { service.revoke(tenants.resolve(tenantId), id); }
}
