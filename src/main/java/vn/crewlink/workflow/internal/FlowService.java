package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class FlowService {
	private final FlowRepository flows;
	private final StepRepository steps;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	FlowService(FlowRepository flows, StepRepository steps, WorkflowMapper mapper, WorkflowAccess access) {
		this.flows = flows; this.steps = steps; this.mapper = mapper; this.access = access;
	}
	@Transactional
	FlowResponse create(UUID tenantId, FlowRequest request) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_CONFIGURE, tenantId);
		if (new HashSet<>(request.approverUserIds()).size() != request.approverUserIds().size())
			throw new IllegalArgumentException("Một người không được lặp trong cùng luồng duyệt");
		request.approverUserIds().forEach(user -> access.requireEligibleApprover(user, tenantId));
		int version = flows.findTopByTenantIdAndDocumentTypeOrderByVersionDesc(tenantId, request.documentType())
				.map(flow -> flow.getVersion() + 1).orElse(1);
		ApprovalFlow flow = flows.saveAndFlush(new ApprovalFlow(tenantId, request.documentType(), version));
		for (int i = 0; i < request.approverUserIds().size(); i++)
			steps.save(new ApprovalStep(flow.getId(), i + 1, request.approverUserIds().get(i)));
		return response(flow);
	}
	@Transactional
	FlowResponse activate(UUID tenantId, UUID id, ActivateFlowRequest request) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_CONFIGURE, tenantId);
		ApprovalFlow flow = find(tenantId, id);
		if (!flow.getStatus().equals("DRAFT")) throw new BusinessConflictException("Chỉ được kích hoạt bản nháp");
		if (request.effectiveFrom().isBefore(LocalDate.now()))
			throw new IllegalArgumentException("Không được kích hoạt luồng trong quá khứ");
		if (steps.countByFlowId(id) == 0) throw new BusinessConflictException("Luồng chưa có cấp duyệt");
		flows.findByTenantIdAndDocumentTypeAndEffectiveToIsNullAndEffectiveFromIsNotNull(
				tenantId, flow.getDocumentType()).ifPresent(previous -> {
			if (!request.effectiveFrom().isAfter(previous.getEffectiveFrom()))
				throw new BusinessConflictException("Ngày hiệu lực phải sau phiên bản đang mở");
			previous.retire(request.effectiveFrom());
			// Ràng buộc khoảng hiệu lực phải thấy bản cũ đã đóng trước khi mở bản mới.
			flows.saveAndFlush(previous);
		});
		flow.activate(request.effectiveFrom());
		return response(flow);
	}
	@Transactional(readOnly = true)
	List<FlowResponse> list(UUID tenantId) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_READ, tenantId);
		return flows.findByTenantIdOrderByDocumentTypeAscVersionDesc(tenantId).stream().map(this::response).toList();
	}
	@Transactional(readOnly = true)
	FlowResponse get(UUID tenantId, UUID id) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_READ, tenantId);
		return response(find(tenantId, id));
	}
	private ApprovalFlow find(UUID tenantId, UUID id) {
		return flows.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy luồng duyệt: " + id));
	}
	private FlowResponse response(ApprovalFlow flow) {
		return mapper.toResponse(flow, steps.findByFlowIdOrderByStepOrder(flow.getId()).stream()
				.map(ApprovalStep::getApproverUserId).toList());
	}
}
