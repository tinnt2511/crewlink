package vn.crewlink.employee;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Phát ra khi một điều động (assignment) mới của nhân viên có hiệu lực —
 * điều chuyển, bổ nhiệm, điều động công trình, hoặc đổi quản lý trực tiếp.
 * <p>
 * {@code tenantId} là khóa tenant của node đồ thị (khóa duy nhất {@code (tenantId, id)}); event lưu từ phiên bản cũ
 * có thể thiếu field này (null) — projector bỏ qua và để đối soát sửa.
 * <p>
 * {@code occurredAt} đóng vai trò seq: consumer (vd. graph projector) dùng nó
 * để bỏ qua event đến muộn/không đúng thứ tự khi MERGE dữ liệu idempotent.
 */
public record EmployeeAssignmentChanged(
		UUID assignmentId,
		UUID tenantId,
		UUID employeeId,
		UUID orgUnitId,
		UUID positionId,
		UUID workSiteId,
		UUID managerId,
		String assignmentType,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		boolean canceled,
		Instant occurredAt) {
	public EmployeeAssignmentChanged(UUID assignmentId, UUID tenantId, UUID employeeId, UUID orgUnitId,
			UUID positionId, UUID workSiteId, UUID managerId, String assignmentType, LocalDate effectiveFrom,
			LocalDate effectiveTo, Instant occurredAt) {
		this(assignmentId, tenantId, employeeId, orgUnitId, positionId, workSiteId, managerId, assignmentType,
				effectiveFrom, effectiveTo, false, occurredAt);
	}
}
