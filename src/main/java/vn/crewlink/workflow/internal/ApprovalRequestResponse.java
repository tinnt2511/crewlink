package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;

record ApprovalRequestResponse(UUID id, UUID tenantId, UUID flowId, String documentType, UUID documentId,
		UUID requesterUserId, int currentStep, String status, Instant completedAt,
		Instant createdAt, Instant updatedAt) {}
