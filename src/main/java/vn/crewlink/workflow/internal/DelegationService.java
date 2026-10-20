package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.workflow.DelegationChanged;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class DelegationService {
	private final DelegationRepository delegations;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	private final NotificationService notifications;
	DelegationService(DelegationRepository delegations, WorkflowMapper mapper, WorkflowAccess access,
			NotificationService notifications) {
		this.delegations = delegations; this.mapper = mapper; this.access = access;
		this.notifications = notifications;
  }
	private final ApplicationEventPublisher events;
	DelegationService(DelegationRepository delegations, WorkflowMapper mapper, WorkflowAccess access, ApplicationEventPublisher events) {
		this.delegations = delegations; this.mapper = mapper; this.access = access; this.events = events;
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
		ApprovalDelegation saved = delegations.save(new ApprovalDelegation(tenantId, principal,
				request.delegateUserId(), request.effectiveFrom(), request.effectiveTo(), request.reason()));
		String toDate = request.effectiveTo() == null ? "—" : request.effectiveTo().toString();
		notifications.notify(new NotificationCommand(
				tenantId, request.delegateUserId(), "DELEGATION_GRANTED",
				Map.of("fromDate", request.effectiveFrom().toString(), "toDate", toDate),
				Map.of("path", "/workflow"), null,
				"workflow:delegation:" + saved.getId(), null));
		publish(saved, false);
		return mapper.toResponse(saved);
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
		publish(delegation, true);
	}
	private void publish(ApprovalDelegation d, boolean revoked) {
		events.publishEvent(new DelegationChanged(d.getTenantId(), d.getId(), d.getPrincipalUserId(), d.getDelegateUserId(),
				d.getEffectiveFrom(), d.getEffectiveTo(), revoked, java.time.Instant.now()));
	}
}
