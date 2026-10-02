package vn.crewlink.workflow;

import java.util.UUID;

/** Public API để module sở hữu tài liệu gửi một định danh đã được xác thực nghiệp vụ. */
public interface ApprovalGateway {
	UUID submit(UUID tenantId, String documentType, UUID documentId);
}
