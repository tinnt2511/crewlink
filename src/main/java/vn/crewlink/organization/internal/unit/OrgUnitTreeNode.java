package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record OrgUnitTreeNode(
		UUID id,
		UUID tenantId,
		String code,
		String name,
		UUID parentId,
		UUID headEmployeeId,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		List<OrgUnitTreeNode> children) {
}
