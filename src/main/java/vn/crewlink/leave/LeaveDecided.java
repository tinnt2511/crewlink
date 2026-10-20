package vn.crewlink.leave;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Phát sau khi đơn được duyệt/từ chối để module công tính lại các ngày bị ảnh hưởng; không mang lý do đơn.
 * {@code occurredAt} là seq cho consumer idempotent (read model đồ thị).
 */
public record LeaveDecided(UUID tenantId, UUID employeeId, String kind, LocalDate startDate, LocalDate endDate, String outcome, Instant occurredAt) {}
