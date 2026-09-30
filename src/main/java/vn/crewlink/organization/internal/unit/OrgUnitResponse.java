package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.UUID;

record OrgUnitResponse(
		UUID id,
		UUID tenantId,
		String code,
		UUID versionId,
		String name,
		UUID parentId,
		UUID headEmployeeId,
		LocalDate effectiveFrom,
		LocalDate effectiveTo) {
}
