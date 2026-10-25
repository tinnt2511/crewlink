package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Người duyệt một cấp của request ORG_TREE, chốt lúc nộp đơn (không đổi nếu cây tổ chức thay đổi sau đó, trừ khi leo thang). */
@Entity
@Table(name = "approval_request_steps")
class ApprovalRequestStep extends BaseEntity {
	@Column(name = "request_id", nullable = false, updatable = false)
	private UUID requestId;
	@Column(name = "step_order", nullable = false, updatable = false)
	private int stepOrder;
	@Column(name = "org_unit_id", updatable = false)
	private UUID orgUnitId;
	/** Người được giao theo cây (trưởng đơn vị); quyết định ghi nhận dưới tên người này. */
	@Column(name = "approver_user_id", nullable = false, updatable = false)
	private UUID approverUserId;
	/** Người thực sự nhận việc: chính {@code approverUserId} hoặc người được ủy quyền. */
	@Column(name = "assignee_user_id", nullable = false, updatable = false)
	private UUID assigneeUserId;
	@Column(name = "delegation_id", updatable = false)
	private UUID delegationId;
	@Column(name = "assigned_at", nullable = false)
	private Instant assignedAt;
	@Column(name = "escalated_at")
	private Instant escalatedAt;
	protected ApprovalRequestStep() {}
	ApprovalRequestStep(UUID requestId, int stepOrder, UUID orgUnitId, UUID approverUserId, UUID assigneeUserId,
			UUID delegationId, Instant assignedAt) {
		this.requestId = requestId; this.stepOrder = stepOrder; this.orgUnitId = orgUnitId;
		this.approverUserId = approverUserId; this.assigneeUserId = assigneeUserId;
		this.delegationId = delegationId; this.assignedAt = assignedAt;
	}
	void assignedNow(Instant time) { assignedAt = time; }
	void escalated(Instant time) { escalatedAt = time; }
	public UUID getRequestId() { return requestId; }
	public int getStepOrder() { return stepOrder; }
	public UUID getOrgUnitId() { return orgUnitId; }
	public UUID getApproverUserId() { return approverUserId; }
	public UUID getAssigneeUserId() { return assigneeUserId; }
	public UUID getDelegationId() { return delegationId; }
	public Instant getAssignedAt() { return assignedAt; }
	public Instant getEscalatedAt() { return escalatedAt; }
}
