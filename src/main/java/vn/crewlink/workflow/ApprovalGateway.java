package vn.crewlink.workflow;

import java.util.UUID;

/** Public API để module sở hữu tài liệu gửi một định danh đã được xác thực nghiệp vụ. */
public interface ApprovalGateway {
	UUID submit(UUID tenantId, String documentType, UUID documentId);

	/**
	 * Gửi thay nhân viên: chuỗi người duyệt theo cây tổ chức tính theo {@code subjectEmployeeId} (nhân viên có thể chưa có
	 * tài khoản), người gọi vẫn là người nộp. Nhân viên đó và người nộp không tự duyệt được đơn này.
	 */
	UUID submitFor(UUID tenantId, String documentType, UUID documentId, UUID subjectEmployeeId);
}
