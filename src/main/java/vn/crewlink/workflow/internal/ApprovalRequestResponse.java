package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;

record ApprovalRequestResponse(UUID id, UUID tenantId, UUID flowId, String documentType, UUID documentId,
		UUID requesterUserId, int currentStep, String status, String approverSource, Instant completedAt,
		Instant createdAt, Instant updatedAt, UUID currentApproverUserId, boolean canDecide) {
	/** Bổ sung người duyệt của cấp đang chờ và việc người đang đăng nhập có quyền quyết định (trực tiếp hoặc qua ủy quyền) hay không. */
	ApprovalRequestResponse withApprover(UUID approverUserId, boolean decidable) {
		return new ApprovalRequestResponse(id, tenantId, flowId, documentType, documentId, requesterUserId, currentStep,
				status, approverSource, completedAt, createdAt, updatedAt, approverUserId, decidable);
	}
}
