package vn.crewlink.workflow.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_steps")
class ApprovalStep extends BaseEntity {
	@Column(name = "flow_id", nullable = false, updatable = false)
	private UUID flowId;
	@Column(name = "step_order", nullable = false, updatable = false)
	private int stepOrder;
	@Column(name = "approver_user_id", nullable = false, updatable = false)
	private UUID approverUserId;
	protected ApprovalStep() {}
	ApprovalStep(UUID flowId, int stepOrder, UUID approverUserId) {
		this.flowId = flowId; this.stepOrder = stepOrder; this.approverUserId = approverUserId;
	}
	public UUID getFlowId() { return flowId; }
	public int getStepOrder() { return stepOrder; }
	public UUID getApproverUserId() { return approverUserId; }
}
