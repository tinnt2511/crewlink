package vn.crewlink.policy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Trạng thái ĐẦY ĐỦ của một chính sách (nội dung + toàn bộ lượt gán) sau mỗi thay đổi, nên consumer thay thế cả tập cạnh và
 * replay idempotent. {@code assignments[].targetType} là một trong {@link PolicyTargetTypes#ALL}.
 */
public record PolicyChanged(UUID tenantId, UUID policyId, String type, String name, Map<String, Object> value,
		List<Assignment> assignments, Instant occurredAt) {
	public record Assignment(UUID assignmentId, String targetType, UUID targetId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
}
