package vn.crewlink.workflow.internal;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_APPROVE;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_READ;
import static vn.crewlink.workflow.WorkflowPermissions.WORKFLOW_SUBMIT;

@RestController
@RequestMapping("/api/workflow/tenants/{tenantId}/requests")
class ApprovalController {
	private final ApprovalService service;
	private final WorkflowTenantResolver tenants;
	ApprovalController(ApprovalService service, WorkflowTenantResolver tenants) { this.service = service; this.tenants = tenants; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	List<ApprovalRequestResponse> list(@PathVariable String tenantId) { return service.list(tenants.resolve(tenantId)); }
	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	ApprovalRequestResponse get(@PathVariable String tenantId, @PathVariable UUID id) { return service.get(tenants.resolve(tenantId), id); }
	@GetMapping("/{id}/history")
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	List<DecisionResponse> history(@PathVariable String tenantId, @PathVariable UUID id) { return service.history(tenants.resolve(tenantId), id); }
	@GetMapping("/{id}/chain")
	@PreAuthorize("hasAuthority('" + WORKFLOW_READ + "')")
	RequestChainResponse chain(@PathVariable String tenantId, @PathVariable UUID id) { return service.chain(tenants.resolve(tenantId), id); }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + WORKFLOW_SUBMIT + "')")
	ApprovalRequestResponse submit(@PathVariable String tenantId, @Valid @RequestBody SubmitApprovalRequest request) {
		return service.submitRequest(tenants.resolve(tenantId), request.documentType(), request.documentId(), null);
	}
	@PostMapping("/{id}/decisions")
	@PreAuthorize("hasAuthority('" + WORKFLOW_APPROVE + "')")
	ApprovalRequestResponse decide(@PathVariable String tenantId, @PathVariable UUID id,
			@Valid @RequestBody DecisionRequest request) { return service.decide(tenants.resolve(tenantId), id, request); }
}
