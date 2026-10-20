package vn.crewlink.roster;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Dây chuyền được tạo/đổi; {@code requirements} là toàn bộ kỹ năng bắt buộc hiện tại (consumer thay thế cả tập). */
public record LineChanged(UUID tenantId, UUID lineId, String code, String name, List<Requirement> requirements,
		Instant occurredAt) {
	public record Requirement(UUID skillId, int minLevel) {}
}
