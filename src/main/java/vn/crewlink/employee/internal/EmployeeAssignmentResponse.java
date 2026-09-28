package vn.crewlink.employee.internal;

import java.time.LocalDate;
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
		LocalDate effectiveTo) {

	static EmployeeAssignmentResponse from(EmployeeAssignment a) {
		return new EmployeeAssignmentResponse(a.getId(), a.getEmployeeId(), a.getOrgUnitId(), a.getPositionId(),
				a.getWorkSiteId(), a.getManagerId(), a.getAssignmentType(), a.getEffectiveFrom(), a.getEffectiveTo());
	}
}
