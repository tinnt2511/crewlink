package vn.crewlink.organization;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Phát ra khi một đơn vị tổ chức (OrgUnit) được tạo mới hoặc phiên bản
 * (OrgUnitVersion) mới có hiệu lực — đổi tên, đổi đơn vị cha, đổi trưởng đơn vị.
 * <p>
 * {@code occurredAt} dùng cho consumer idempotent (như graph projector).
 */
public record OrgUnitChanged(
		UUID orgUnitId,
		UUID tenantId,
		String code,
		UUID versionId,
		UUID parentId,
		String name,
		UUID headEmployeeId,
		LocalDate effectiveFrom,
		LocalDate effectiveTo,
		Instant occurredAt) {
}
