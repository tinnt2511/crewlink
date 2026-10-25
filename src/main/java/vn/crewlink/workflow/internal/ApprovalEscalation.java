package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_escalations")
class ApprovalEscalation extends BaseEntity {
	@Column(name = "request_id", nullable = false, updatable = false)
	private UUID requestId;
	@Column(name = "from_step", nullable = false, updatable = false)
	private int fromStep;
	@Column(name = "to_step", nullable = false, updatable = false)
	private int toStep;
	@Column(name = "from_assignee_user_id", nullable = false, updatable = false)
	private UUID fromAssigneeUserId;
	@Column(name = "to_assignee_user_id", nullable = false, updatable = false)
	private UUID toAssigneeUserId;
	@Column(name = "escalated_at", nullable = false, updatable = false)
	private Instant escalatedAt;
	protected ApprovalEscalation() {}
	ApprovalEscalation(UUID requestId, int fromStep, int toStep, UUID fromAssigneeUserId, UUID toAssigneeUserId, Instant escalatedAt) {
		this.requestId = requestId; this.fromStep = fromStep; this.toStep = toStep;
		this.fromAssigneeUserId = fromAssigneeUserId; this.toAssigneeUserId = toAssigneeUserId; this.escalatedAt = escalatedAt;
	}
	public UUID getRequestId() { return requestId; }
	public int getFromStep() { return fromStep; }
	public int getToStep() { return toStep; }
	public UUID getFromAssigneeUserId() { return fromAssigneeUserId; }
	public UUID getToAssigneeUserId() { return toAssigneeUserId; }
	public Instant getEscalatedAt() { return escalatedAt; }
}
