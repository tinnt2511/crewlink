package vn.crewlink.organization.internal.unit;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

record OrgUnitVersionResponse(
		UUID id, UUID orgUnitId, UUID parentId, String name, UUID headEmployeeId,
		LocalDate effectiveFrom, LocalDate effectiveTo, Instant createdAt, Instant updatedAt) {
}
