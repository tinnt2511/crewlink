package vn.crewlink.employee.internal.assignment;

import java.time.LocalDate;
import java.time.Instant;
import java.util.UUID;

record EmployeeAssignmentResponse(
		UUID id,
		UUID employeeId,
		UUID orgUnitId,
		UUID positionId,
		UUID workSiteId,
		UUID managerId,
		String assignmentType,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		String reason,
		String status,
		Instant canceledAt,
		UUID canceledBy,
		String cancellationReason) {

	static EmployeeAssignmentResponse from(EmployeeAssignment assignment) {
		return new EmployeeAssignmentResponse(
				assignment.getId(),
				assignment.getEmployeeId(),
				assignment.getOrgUnitId(),
				assignment.getPositionId(),
				assignment.getWorkSiteId(),
				assignment.getManagerId(),
				assignment.getAssignmentType(),
				assignment.getEffectiveFrom(),
				assignment.getEffectiveTo(),
				assignment.getReason(),
				assignment.getStatus(),
				assignment.getCanceledAt(),
				assignment.getCanceledBy(),
				assignment.getCancellationReason());
	}
}
