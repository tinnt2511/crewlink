package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.workflow.ApprovalFinished;
import vn.crewlink.workflow.ApprovalGateway;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class ApprovalService implements ApprovalGateway {
	private final FlowRepository flows;
	private final StepRepository steps;
	private final RequestRepository requests;
	private final DecisionRepository decisions;
	private final DelegationRepository delegations;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	private final ApplicationEventPublisher events;
	private final NotificationService notifications;
	ApprovalService(FlowRepository flows, StepRepository steps, RequestRepository requests,
			DecisionRepository decisions, DelegationRepository delegations, WorkflowMapper mapper,
			WorkflowAccess access, ApplicationEventPublisher events, NotificationService notifications) {
		this.flows = flows; this.steps = steps; this.requests = requests; this.decisions = decisions;
		this.delegations = delegations; this.mapper = mapper; this.access = access; this.events = events;
		this.notifications = notifications;
	}

	@Override
	@Transactional
	public UUID submit(UUID tenantId, String documentType, UUID documentId) {
		return submitRequest(tenantId, documentType, documentId).id();
	}

	@Transactional
	ApprovalRequestResponse submitRequest(UUID tenantId, String documentType, UUID documentId) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_SUBMIT, tenantId);
		if (documentType == null || !documentType.matches("[A-Z0-9_]{2,80}") || documentId == null)
			throw new IllegalArgumentException("Loại tài liệu hoặc ID không hợp lệ");
		ApprovalFlow flow = flows.effective(tenantId, documentType, LocalDate.now())
				.orElseThrow(() -> new BusinessConflictException("Chưa có luồng duyệt hiệu lực cho loại tài liệu"));
		ApprovalRequest saved = requests.save(new ApprovalRequest(tenantId, flow.getId(),
				documentType, documentId, access.userId()));
		notifyCurrentAssignee(saved);
		return mapper.toResponse(saved);
	}

	@Transactional(readOnly = true)
	ApprovalRequestResponse get(UUID tenantId, UUID id) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_READ, tenantId);
		ApprovalRequest request = find(tenantId, id);
		requireReader(request);
		return enrich(request);
	}

	@Transactional(readOnly = true)
	List<ApprovalRequestResponse> list(UUID tenantId) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_READ, tenantId);
		return requests.findByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(this::enrich).toList();
	}

	@Transactional(readOnly = true)
	List<DecisionResponse> history(UUID tenantId, UUID id) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_READ, tenantId);
		ApprovalRequest request = find(tenantId, id);
		requireReader(request);
		return decisions.findByRequestIdOrderByStepOrder(id).stream().map(mapper::toResponse).toList();
	}

	@Transactional
	ApprovalRequestResponse decide(UUID tenantId, UUID id, DecisionRequest decision) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_APPROVE, tenantId);
		ApprovalRequest request = requests.lockByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu duyệt: " + id));
		if (!request.getStatus().equals("PENDING")) throw new BusinessConflictException("Yêu cầu đã kết thúc");
		ApprovalStep step = steps.findByFlowIdAndStepOrder(request.getFlowId(), request.getCurrentStep())
				.orElseThrow(() -> new IllegalStateException("Luồng duyệt thiếu cấp đang chờ"));
		UUID actor = access.userId();
		if (actor.equals(request.getRequesterUserId())) throw new AccessDeniedException("Không được tự duyệt yêu cầu của mình");
		access.requireEligibleApprover(step.getApproverUserId(), tenantId);
		UUID delegationId = null;
		if (!actor.equals(step.getApproverUserId())) {
			delegationId = delegations.active(tenantId, step.getApproverUserId(), actor, LocalDate.now())
					.orElseThrow(() -> new AccessDeniedException("Không được giao duyệt cấp này")).getId();
		}
		Instant now = Instant.now();
		decisions.save(new ApprovalDecision(id, request.getCurrentStep(), step.getApproverUserId(), actor,
				delegationId, decision.decision().name(), decision.comment(), now));
		if (decision.decision() == DecisionValue.REJECTED) {
			request.finish("REJECTED", now);
		} else if (steps.countByFlowId(request.getFlowId()) == request.getCurrentStep()) {
			request.finish("APPROVED", now);
		} else {
			request.advance();
			notifyCurrentAssignee(request);
		}
		if (!request.getStatus().equals("PENDING")) {
			events.publishEvent(new ApprovalFinished(id, tenantId, request.getDocumentType(),
					request.getDocumentId(), request.getStatus(), request.getRequesterUserId(), now));
		}
		return mapper.toResponse(request);
	}

	private void notifyCurrentAssignee(ApprovalRequest request) {
		ApprovalStep step = steps.findByFlowIdAndStepOrder(request.getFlowId(), request.getCurrentStep()).orElse(null);
		if (step == null) {
			return;
		}
		String stepKey = "workflow:task:" + request.getId() + ":step:" + request.getCurrentStep();
		Map<String, String> params = Map.of(
				"documentType", request.getDocumentType(),
				"currentStep", String.valueOf(request.getCurrentStep()));
		Map<String, String> data = Map.of("path", "/workflow");
		notifications.notify(new NotificationCommand(
				request.getTenantId(), step.getApproverUserId(), "TASK_ASSIGNED",
				params, data, null, stepKey, null));
		for (ApprovalDelegation delegation : delegations.activeForPrincipal(
				request.getTenantId(), step.getApproverUserId(), LocalDate.now())) {
			UUID delegate = delegation.getDelegateUserId();
			if (delegate.equals(step.getApproverUserId())) continue;
			notifications.notify(new NotificationCommand(
					request.getTenantId(), delegate, "TASK_ASSIGNED",
					params, data, null, stepKey + ":delegate:" + delegate, null));
		}
	}

	private ApprovalRequestResponse enrich(ApprovalRequest request) {
		ApprovalRequestResponse base = mapper.toResponse(request);
		if (!request.getStatus().equals("PENDING")) return base;
		ApprovalStep step = steps.findByFlowIdAndStepOrder(request.getFlowId(), request.getCurrentStep()).orElse(null);
		if (step == null) return base;
		UUID actor = access.userId(), approver = step.getApproverUserId();
		boolean decidable = !actor.equals(request.getRequesterUserId()) && (actor.equals(approver)
				|| delegations.active(request.getTenantId(), approver, actor, LocalDate.now()).isPresent());
		return base.withApprover(approver, decidable);
	}

	private ApprovalRequest find(UUID tenantId, UUID id) {
		return requests.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu duyệt: " + id));
	}
	private void requireReader(ApprovalRequest request) {
		UUID actor = access.userId();
		if (actor.equals(request.getRequesterUserId())
				|| access.canCompany(WorkflowPermissions.WORKFLOW_READ, request.getTenantId())) return;
		boolean assigned = steps.findByFlowIdOrderByStepOrder(request.getFlowId()).stream().anyMatch(step ->
				actor.equals(step.getApproverUserId()) || delegations.active(request.getTenantId(),
						step.getApproverUserId(), actor, LocalDate.now()).isPresent());
		if (!assigned) throw new AccessDeniedException("Không được xem yêu cầu duyệt này");
	}
}
