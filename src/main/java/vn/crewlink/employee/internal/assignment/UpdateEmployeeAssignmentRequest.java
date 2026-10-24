package vn.crewlink.employee.internal.assignment;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Sửa thông tin quyết định mà không thay đổi ngày bắt đầu, tránh làm xáo trộn timeline. */
record UpdateEmployeeAssignmentRequest(
		@NotNull UUID orgUnitId,
		@NotNull UUID positionId,
		UUID workSiteId,
		UUID managerId,
		@NotBlank @Size(max = 30) String assignmentType,
		@Size(max = 500) String reason) {
}
