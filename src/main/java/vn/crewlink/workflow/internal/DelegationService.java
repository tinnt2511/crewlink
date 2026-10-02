package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class DelegationService {
	private final DelegationRepository delegations;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	DelegationService(DelegationRepository delegations, WorkflowMapper mapper, WorkflowAccess access) {
		this.delegations = delegations; this.mapper = mapper; this.access = access;
	}
	@Transactional
	DelegationResponse create(UUID tenantId, DelegationRequest request) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_DELEGATE, tenantId);
		UUID principal = access.userId();
		if (principal.equals(request.delegateUserId())) throw new IllegalArgumentException("Không được tự ủy quyền cho chính mình");
		if (request.effectiveFrom().isBefore(LocalDate.now()))
			throw new IllegalArgumentException("Không được tạo ủy quyền trong quá khứ");
		if (request.effectiveTo() != null && !request.effectiveTo().isAfter(request.effectiveFrom()))
			throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
		access.requireEligibleApprover(request.delegateUserId(), tenantId);
		return mapper.toResponse(delegations.save(new ApprovalDelegation(tenantId, principal,
				request.delegateUserId(), request.effectiveFrom(), request.effectiveTo(), request.reason())));
	}
	@Transactional(readOnly = true)
	List<DelegationResponse> mine(UUID tenantId) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_DELEGATE, tenantId);
		return delegations.findByTenantIdAndPrincipalUserIdOrderByEffectiveFromDesc(tenantId, access.userId())
				.stream().map(mapper::toResponse).toList();
	}
	@Transactional
	void revoke(UUID tenantId, UUID id) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_DELEGATE, tenantId);
		ApprovalDelegation delegation = delegations.findByIdAndTenantIdAndPrincipalUserId(id, tenantId, access.userId())
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy ủy quyền: " + id));
		if (delegation.getRevokedAt() != null) throw new BusinessConflictException("Ủy quyền đã được thu hồi");
		delegation.revoke();
	}
}
