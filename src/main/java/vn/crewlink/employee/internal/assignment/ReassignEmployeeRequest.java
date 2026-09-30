package vn.crewlink.employee.internal.assignment;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

record ReassignEmployeeRequest(
		@NotNull UUID orgUnitId,
		@NotNull UUID positionId,
		UUID workSiteId,
		UUID managerId,
		@NotNull String assignmentType,
		@NotNull LocalDate effectiveFrom,
		String reason) {
}
