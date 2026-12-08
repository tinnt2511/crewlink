package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.workflow.ApprovalFinished;
import vn.crewlink.workflow.ApprovalGateway;
import vn.crewlink.workflow.ApproverUnavailableException;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class ApprovalService implements ApprovalGateway {
	private static final Logger log = LoggerFactory.getLogger(ApprovalService.class);
	/** Người duyệt của một cấp: {@code approver} là người được giao (ghi vào lịch sử), {@code assignee} là người nhận việc. */
	record Assignment(UUID approver, UUID assignee, UUID delegationId) {}
	private final FlowRepository flows;
	private final StepRepository steps;
	private final RequestRepository requests;
	private final DecisionRepository decisions;
	private final DelegationRepository delegations;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	private final ApplicationEventPublisher events;
	private final NotificationService notifications;
	private final RequestStepRepository requestSteps;
	private final EscalationRepository escalations;
	private final OrgTreeApprovers orgTree;
	ApprovalService(FlowRepository flows, StepRepository steps, RequestRepository requests,
			DecisionRepository decisions, DelegationRepository delegations, WorkflowMapper mapper,
			WorkflowAccess access, ApplicationEventPublisher events, NotificationService notifications,
			RequestStepRepository requestSteps, EscalationRepository escalations, OrgTreeApprovers orgTree) {
		this.flows = flows; this.steps = steps; this.requests = requests; this.decisions = decisions;
		this.delegations = delegations; this.mapper = mapper; this.access = access; this.events = events;
		this.notifications = notifications; this.requestSteps = requestSteps; this.escalations = escalations;
		this.orgTree = orgTree;
	}

	@Override
	@Transactional
	public UUID submit(UUID tenantId, String documentType, UUID documentId) {
		return submitRequest(tenantId, documentType, documentId, null).id();
	}

	@Override
	@Transactional
	public UUID submitFor(UUID tenantId, String documentType, UUID documentId, UUID subjectEmployeeId) {
		return submitRequest(tenantId, documentType, documentId, subjectEmployeeId).id();
	}

	@Transactional
	ApprovalRequestResponse submitRequest(UUID tenantId, String documentType, UUID documentId, UUID subjectEmployeeId) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_SUBMIT, tenantId);
		if (documentType == null || !documentType.matches("[A-Z0-9_]{2,80}") || documentId == null)
			throw new IllegalArgumentException("Loại tài liệu hoặc ID không hợp lệ");
		ApprovalFlow flow = flows.effective(tenantId, documentType, LocalDate.now())
				.orElseThrow(() -> new BusinessConflictException("Chưa có luồng duyệt hiệu lực cho loại tài liệu"));
		UUID requester = access.userId();
		// Người nộp không tự duyệt được đơn của mình: nếu là người duyệt của một cấp cố định thì đơn sẽ kẹt PENDING vĩnh viễn.
		UUID subjectUser = subjectEmployeeId == null ? null : orgTree.userOfEmployee(subjectEmployeeId);
		if (flow.usesFixedSteps() && steps.findByFlowIdOrderByStepOrder(flow.getId()).stream()
				.anyMatch(step -> requester.equals(step.getApproverUserId()) || step.getApproverUserId().equals(subjectUser)))
			throw new BusinessConflictException("Bạn là người duyệt của luồng này nên không tự nộp đơn được; "
					+ "hãy thêm người duyệt khác vào luồng hoặc nhờ người có quyền tạo đơn thay");
		List<OrgTreeApprovers.Level> levels = null;
		if (flow.isOrgTree()) levels = resolveOrgTree(flow, tenantId, requester, subjectEmployeeId);
		String source = !flow.isOrgTree() ? "FIXED" : levels != null ? "ORG_TREE" : "FIXED_FALLBACK";
		ApprovalRequest saved = requests.save(new ApprovalRequest(tenantId, flow.getId(),
				documentType, documentId, requester, source));
		if (levels != null) {
			Instant now = Instant.now();
			for (OrgTreeApprovers.Level level : levels)
				requestSteps.save(new ApprovalRequestStep(saved.getId(), level.level(), level.orgUnitId(),
						level.approverUserId(), level.assigneeUserId(), level.delegationId(), now));
		}
		else if (flow.isOrgTree()) {
			notifications.notify(new NotificationCommand(tenantId, requester, "APPROVAL_CHAIN_FALLBACK",
					Map.of("documentType", documentType), Map.of("path", "/workflow"), null,
					"workflow:fallback:" + saved.getId(), null));
		}
		notifyCurrentAssignee(saved);
		return mapper.toResponse(saved);
	}

	/**
	 * Chốt người duyệt từng cấp theo cây tổ chức. Trả null khi phải quay về luồng cấu hình cứng (graph lỗi hoặc không xác định
	 * được người duyệt, và luồng cho phép FALLBACK); ngược lại ném lỗi để từ chối nộp đơn.
	 */
	private List<OrgTreeApprovers.Level> resolveOrgTree(ApprovalFlow flow, UUID tenantId, UUID requester, UUID subjectEmployeeId) {
		boolean fallback = "FALLBACK".equals(flow.getOnGraphFailure());
		try {
			List<OrgTreeApprovers.Level> levels = orgTree.resolve(tenantId, requester, subjectEmployeeId, LocalDate.now(), flow.getOrgLevels());
			if (!levels.isEmpty()) return levels;
			if (!fallback) throw new BusinessConflictException("Không xác định được người duyệt theo cây tổ chức cho người nộp đơn");
			log.info("Không xác định được người duyệt theo cây tổ chức, dùng luồng cấu hình cứng (tenant {}, người nộp {})", tenantId, requester);
		}
		catch (ApproverUnavailableException ex) {
			if (!fallback) throw ex;
			log.warn("Không tra được chuỗi người duyệt, dùng luồng cấu hình cứng (tenant {}, người nộp {})", tenantId, requester, ex);
		}
		return null;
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
		Assignment step = assignment(request, request.getCurrentStep());
		if (step == null) throw new IllegalStateException("Luồng duyệt thiếu cấp đang chờ");
		UUID actor = access.userId();
		if (actor.equals(request.getRequesterUserId())) throw new AccessDeniedException("Không được tự duyệt yêu cầu của mình");
		access.requireEligibleApprover(step.approver(), tenantId);
		UUID delegationId = null;
		if (!actor.equals(step.approver())) {
			delegationId = delegations.active(tenantId, step.approver(), actor, LocalDate.now())
					.orElseThrow(() -> new AccessDeniedException("Không được giao duyệt cấp này")).getId();
		}
		Instant now = Instant.now();
		decisions.save(new ApprovalDecision(id, request.getCurrentStep(), step.approver(), actor,
				delegationId, decision.decision().name(), decision.comment(), now));
		if (decision.decision() == DecisionValue.REJECTED) {
			request.finish("REJECTED", now);
		} else if (totalSteps(request) == request.getCurrentStep()) {
			request.finish("APPROVED", now);
		} else {
			request.advance();
			if (request.isOrgTree()) // đồng hồ leo thang của cấp mới bắt đầu từ lúc cấp này được giao việc
				requestSteps.findByRequestIdAndStepOrder(id, request.getCurrentStep()).ifPresent(s -> s.assignedNow(now));
			notifyCurrentAssignee(request);
		}
		if (!request.getStatus().equals("PENDING")) {
			events.publishEvent(new ApprovalFinished(id, tenantId, request.getDocumentType(),
					request.getDocumentId(), request.getStatus(), request.getRequesterUserId(), now));
		}
		return mapper.toResponse(request);
	}

	/** Cấp đang chờ của request: từ chuỗi đã chốt (ORG_TREE) hoặc từ luồng cấu hình cứng. */
	Assignment assignment(ApprovalRequest request, int order) {
		if (request.isOrgTree()) {
			return requestSteps.findByRequestIdAndStepOrder(request.getId(), order)
					.map(s -> new Assignment(s.getApproverUserId(), s.getAssigneeUserId(), s.getDelegationId())).orElse(null);
		}
		return steps.findByFlowIdAndStepOrder(request.getFlowId(), order)
				.map(s -> new Assignment(s.getApproverUserId(), s.getApproverUserId(), null)).orElse(null);
	}
	private long totalSteps(ApprovalRequest request) {
		return request.isOrgTree() ? requestSteps.countByRequestId(request.getId()) : steps.countByFlowId(request.getFlowId());
	}

	void notifyCurrentAssignee(ApprovalRequest request) {
		Assignment step = assignment(request, request.getCurrentStep());
		if (step == null) {
			return;
		}
		String stepKey = "workflow:task:" + request.getId() + ":step:" + request.getCurrentStep();
		Map<String, String> params = Map.of(
				"documentType", request.getDocumentType(),
				"currentStep", String.valueOf(request.getCurrentStep()));
		Map<String, String> data = Map.of("path", "/workflow");
		notifications.notify(new NotificationCommand(
				request.getTenantId(), step.assignee(), "TASK_ASSIGNED",
				params, data, null, stepKey, null));
		if (request.isOrgTree()) return; // chuỗi đã chốt đúng một người nhận việc cho mỗi cấp
		for (ApprovalDelegation delegation : delegations.activeForPrincipal(
				request.getTenantId(), step.approver(), LocalDate.now())) {
			UUID delegate = delegation.getDelegateUserId();
			if (delegate.equals(step.approver())) continue;
			notifications.notify(new NotificationCommand(
					request.getTenantId(), delegate, "TASK_ASSIGNED",
					params, data, null, stepKey + ":delegate:" + delegate, null));
		}
	}

	private ApprovalRequestResponse enrich(ApprovalRequest request) {
		ApprovalRequestResponse base = mapper.toResponse(request);
		if (!request.getStatus().equals("PENDING")) return base;
		Assignment step = assignment(request, request.getCurrentStep());
		if (step == null) return base;
		UUID actor = access.userId(), approver = step.approver();
		boolean decidable = !actor.equals(request.getRequesterUserId()) && (actor.equals(approver)
				|| delegations.active(request.getTenantId(), approver, actor, LocalDate.now()).isPresent());
		return base.withApprover(step.assignee(), decidable);
	}

	private ApprovalRequest find(UUID tenantId, UUID id) {
		return requests.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy yêu cầu duyệt: " + id));
	}
	private void requireReader(ApprovalRequest request) {
		UUID actor = access.userId();
		if (actor.equals(request.getRequesterUserId())
				|| access.canCompany(WorkflowPermissions.WORKFLOW_READ, request.getTenantId())) return;
		boolean assigned = chainSteps(request).stream().anyMatch(step ->
				actor.equals(step.approverUserId()) || actor.equals(step.assigneeUserId()) || delegations.active(
						request.getTenantId(), step.approverUserId(), actor, LocalDate.now()).isPresent());
		if (!assigned) throw new AccessDeniedException("Không được xem yêu cầu duyệt này");
	}

	@Transactional(readOnly = true)
	RequestChainResponse chain(UUID tenantId, UUID id) {
		access.requireActorInTenant(WorkflowPermissions.WORKFLOW_READ, tenantId);
		ApprovalRequest request = find(tenantId, id);
		requireReader(request);
		return new RequestChainResponse(request.getApproverSource(), chainSteps(request),
				escalations.findByRequestIdOrderByFromStep(id).stream().map(e -> new RequestChainResponse.Escalation(
						e.getFromStep(), e.getToStep(), e.getFromAssigneeUserId(), e.getToAssigneeUserId(), e.getEscalatedAt())).toList());
	}
	private List<RequestChainResponse.Step> chainSteps(ApprovalRequest request) {
		if (request.isOrgTree()) {
			return requestSteps.findByRequestIdOrderByStepOrder(request.getId()).stream().map(s -> new RequestChainResponse.Step(
					s.getStepOrder(), s.getOrgUnitId(), s.getApproverUserId(), s.getAssigneeUserId(), s.getDelegationId(),
					s.getAssignedAt(), s.getEscalatedAt())).toList();
		}
		return steps.findByFlowIdOrderByStepOrder(request.getFlowId()).stream().map(s -> new RequestChainResponse.Step(
				s.getStepOrder(), null, s.getApproverUserId(), s.getApproverUserId(), null, null, null)).toList();
	}
}
