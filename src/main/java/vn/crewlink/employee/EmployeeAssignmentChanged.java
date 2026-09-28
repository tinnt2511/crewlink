package vn.crewlink.employee;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Phát ra khi một điều động (assignment) mới của nhân viên có hiệu lực —
 * điều chuyển, bổ nhiệm, điều động công trình, hoặc đổi quản lý trực tiếp.
 * <p>
 * {@code occurredAt} đóng vai trò seq: consumer (vd. graph projector) dùng nó
 * để bỏ qua event đến muộn/không đúng thứ tự khi MERGE dữ liệu idempotent.
 */
public record EmployeeAssignmentChanged(
		UUID assignmentId,
		UUID employeeId,
		UUID orgUnitId,
		UUID positionId,
		UUID workSiteId,
		UUID managerId,
		String assignmentType,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		Instant occurredAt) {
}
