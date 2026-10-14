package vn.crewlink.workflow.internal;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_CONFIGURE;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_READ;

@RestController
@RequestMapping("/api/workflow/tenants/{tenantId}/flows")
class FlowController {
	private final FlowService service;
	private final WorkflowTenantResolver tenants;
	FlowController(FlowService service, WorkflowTenantResolver tenants) { this.service = service; this.tenants = tenants; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	List<FlowResponse> list(@PathVariable String tenantId) { return service.list(tenants.resolve(tenantId)); }
	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	FlowResponse get(@PathVariable String tenantId, @PathVariable UUID id) { return service.get(tenants.resolve(tenantId), id); }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + WORKFLOW_CONFIGURE + "')")
	FlowResponse create(@PathVariable String tenantId, @Valid @RequestBody FlowRequest request) {
		return service.create(tenants.resolve(tenantId), request);
	}
	@PutMapping("/{id}/activate")
	@PreAuthorize("hasAuthority('" + WORKFLOW_CONFIGURE + "')")
	FlowResponse activate(@PathVariable String tenantId, @PathVariable UUID id,
			@Valid @RequestBody ActivateFlowRequest request) { return service.activate(tenants.resolve(tenantId), id, request); }
}
