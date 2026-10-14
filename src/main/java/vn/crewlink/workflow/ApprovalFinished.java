package vn.crewlink.workflow;

import java.time.Instant;
import java.util.UUID;

/** Domain event sau commit cho module sở hữu tài liệu cập nhật trạng thái nghiệp vụ. */
public record ApprovalFinished(UUID requestId, UUID tenantId, String documentType, UUID documentId,
		String outcome, UUID requesterUserId, Instant decidedAt) {}
