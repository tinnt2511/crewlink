package vn.crewlink.attendance;

import java.time.Instant;
import java.util.UUID;

/**
 * Phát khi xác nhận bảng công của đơn vị đổi trạng thái. {@code action}: TEAM_CONFIRMED, MANAGER_CONFIRMED, RETURNED.
 * {@code occurredAt} cùng với các định danh tạo khóa idempotent cho người nhận sự kiện.
 */
public record TimesheetReviewChanged(UUID tenantId, UUID orgUnitId, int year, int month, String action,
		Instant disputeUntil, Instant occurredAt) {}
