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
	static final int DEFAULT_ESCALATE_AFTER_HOURS = 24;
	private final FlowRepository flows;
	private final StepRepository steps;
	private final WorkflowMapper mapper;
	private final WorkflowAccess access;
	private final FlowRetargetService retarget;
	FlowService(FlowRepository flows, StepRepository steps, WorkflowMapper mapper, WorkflowAccess access,
			FlowRetargetService retarget) {
		this.flows = flows; this.steps = steps; this.mapper = mapper; this.access = access; this.retarget = retarget;
	}
	@Transactional
	FlowResponse create(UUID tenantId, FlowRequest request) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_CONFIGURE, tenantId);
		boolean orgTree = "ORG_TREE".equals(request.approverSource());
		List<UUID> approvers = request.approverUserIds() == null ? List.of() : request.approverUserIds();
		String onGraphFailure = request.onGraphFailure();
		Integer orgLevels = request.orgLevels(), escalateAfterHours = request.escalateAfterHours();
		if (orgTree) {
			if (orgLevels == null) throw new IllegalArgumentException("Luồng theo cây tổ chức cần số cấp (orgLevels)");
			if (onGraphFailure == null) onGraphFailure = approvers.isEmpty() ? "REJECT" : "FALLBACK";
			if (onGraphFailure.equals("FALLBACK") && approvers.isEmpty())
				throw new IllegalArgumentException("Quay về luồng cấu hình cứng cần danh sách người duyệt");
			if (onGraphFailure.equals("REJECT") && !approvers.isEmpty())
				throw new IllegalArgumentException("Từ chối nộp đơn khi đồ thị lỗi thì không cấu hình người duyệt cố định");
			if (escalateAfterHours == null) escalateAfterHours = DEFAULT_ESCALATE_AFTER_HOURS;
		}
		else {
			if (approvers.isEmpty()) throw new IllegalArgumentException("Luồng duyệt cần ít nhất một người duyệt");
			if (orgLevels != null || onGraphFailure != null || escalateAfterHours != null)
				throw new IllegalArgumentException("orgLevels, onGraphFailure, escalateAfterHours chỉ dùng cho luồng ORG_TREE");
		}
		if (new HashSet<>(approvers).size() != approvers.size())
			throw new IllegalArgumentException("Một người không được lặp trong cùng luồng duyệt");
		approvers.forEach(user -> access.requireEligibleApprover(user, tenantId));
		int version = flows.findTopByTenantIdAndDocumentTypeOrderByVersionDesc(tenantId, request.documentType())
				.map(flow -> flow.getVersion() + 1).orElse(1);
		ApprovalFlow flow = flows.saveAndFlush(new ApprovalFlow(tenantId, request.documentType(), version,
				orgTree ? "ORG_TREE" : "FIXED", orgTree ? orgLevels : null, orgTree ? onGraphFailure : null,
				orgTree ? escalateAfterHours : null));
		for (int i = 0; i < approvers.size(); i++)
			steps.save(new ApprovalStep(flow.getId(), i + 1, approvers.get(i)));
		return response(flow);
	}
	@Transactional
	FlowResponse activate(UUID tenantId, UUID id, ActivateFlowRequest request) {
		access.requireCompany(WorkflowPermissions.WORKFLOW_CONFIGURE, tenantId);
		ApprovalFlow flow = find(tenantId, id);
		if (!flow.getStatus().equals("DRAFT")) throw new BusinessConflictException("Chỉ được kích hoạt bản nháp");
		if (request.effectiveFrom().isBefore(LocalDate.now()))
			throw new IllegalArgumentException("Không được kích hoạt luồng trong quá khứ");
		if (flow.usesFixedSteps() && steps.countByFlowId(id) == 0) throw new BusinessConflictException("Luồng chưa có cấp duyệt");
		flows.findByTenantIdAndDocumentTypeAndEffectiveToIsNullAndEffectiveFromIsNotNull(
				tenantId, flow.getDocumentType()).ifPresent(previous -> {
			if (!request.effectiveFrom().isAfter(previous.getEffectiveFrom()))
				throw new BusinessConflictException("Ngày hiệu lực phải sau phiên bản đang mở");
			previous.retire(request.effectiveFrom());
			// Ràng buộc khoảng hiệu lực phải thấy bản cũ đã đóng trước khi mở bản mới.
			flows.saveAndFlush(previous);
		});
		flow.activate(request.effectiveFrom());
		flows.flush();
		retarget.retargetPending();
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
