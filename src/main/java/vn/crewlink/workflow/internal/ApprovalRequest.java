package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_requests")
class ApprovalRequest extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;
	@Column(name = "flow_id", nullable = false, updatable = false)
	private UUID flowId;
	@Column(name = "document_type", nullable = false, updatable = false, length = 80)
	private String documentType;
	@Column(name = "document_id", nullable = false, updatable = false)
	private UUID documentId;
	@Column(name = "requester_user_id", nullable = false, updatable = false)
	private UUID requesterUserId;
	@Column(name = "current_step", nullable = false)
	private int currentStep = 1;
	@Column(nullable = false, length = 20)
	private String status = "PENDING";
	@Column(name = "approver_source", nullable = false, length = 20)
	private String approverSource = "FIXED";
	@Column(name = "completed_at")
	private Instant completedAt;
	protected ApprovalRequest() {}
	ApprovalRequest(UUID tenantId, UUID flowId, String documentType, UUID documentId, UUID requesterUserId) {
		this.tenantId = tenantId; this.flowId = flowId; this.documentType = documentType;
		this.documentId = documentId; this.requesterUserId = requesterUserId;
	}
	ApprovalRequest(UUID tenantId, UUID flowId, String documentType, UUID documentId, UUID requesterUserId, String approverSource) {
		this(tenantId, flowId, documentType, documentId, requesterUserId);
		this.approverSource = approverSource;
	}
	boolean isOrgTree() { return "ORG_TREE".equals(approverSource); }
	void advance() { currentStep++; }
	void finish(String outcome, Instant time) { status = outcome; completedAt = time; }
	public UUID getTenantId() { return tenantId; }
	public UUID getFlowId() { return flowId; }
	public String getDocumentType() { return documentType; }
	public UUID getDocumentId() { return documentId; }
	public UUID getRequesterUserId() { return requesterUserId; }
	public int getCurrentStep() { return currentStep; }
	public String getStatus() { return status; }
	public String getApproverSource() { return approverSource; }
	public Instant getCompletedAt() { return completedAt; }
}
