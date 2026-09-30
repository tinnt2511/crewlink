package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

record UpdateOrgUnitVersionRequest(
		@NotBlank String name,
		UUID parentId,
		UUID headEmployeeId,
		@NotNull LocalDate effectiveFrom) {
}
