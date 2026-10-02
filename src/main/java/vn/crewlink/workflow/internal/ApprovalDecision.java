package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_decisions")
class ApprovalDecision extends BaseEntity {
	@Column(name = "request_id", nullable = false, updatable = false)
	private UUID requestId;
	@Column(name = "step_order", nullable = false, updatable = false)
	private int stepOrder;
	@Column(name = "approver_user_id", nullable = false, updatable = false)
	private UUID approverUserId;
	@Column(name = "actor_user_id", nullable = false, updatable = false)
	private UUID actorUserId;
	@Column(name = "delegation_id", updatable = false)
	private UUID delegationId;
	@Column(nullable = false, updatable = false, length = 20)
	private String decision;
	@Column(updatable = false, length = 2000)
	private String comment;
	@Column(name = "decided_at", nullable = false, updatable = false)
	private Instant decidedAt;
	protected ApprovalDecision() {}
	ApprovalDecision(UUID requestId, int stepOrder, UUID approverUserId, UUID actorUserId,
			UUID delegationId, String decision, String comment, Instant decidedAt) {
		this.requestId = requestId; this.stepOrder = stepOrder; this.approverUserId = approverUserId;
		this.actorUserId = actorUserId; this.delegationId = delegationId; this.decision = decision;
		this.comment = comment; this.decidedAt = decidedAt;
	}
	public UUID getRequestId() { return requestId; }
	public int getStepOrder() { return stepOrder; }
	public UUID getApproverUserId() { return approverUserId; }
	public UUID getActorUserId() { return actorUserId; }
	public UUID getDelegationId() { return delegationId; }
	public String getDecision() { return decision; }
	public String getComment() { return comment; }
	public Instant getDecidedAt() { return decidedAt; }
}
