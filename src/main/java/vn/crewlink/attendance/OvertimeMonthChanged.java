package vn.crewlink.attendance;

import java.time.Instant;
import java.util.UUID;

/**
 * Tổng phút làm thêm (ngày thường + nghỉ + lễ) của nhân viên trong tháng, phát sau mỗi lần tính lại công ngày.
 * Là tổng tuyệt đối (không phải số gia) nên consumer ghi đè idempotent; {@code occurredAt} chống event đến muộn.
 */
public record OvertimeMonthChanged(UUID tenantId, UUID employeeId, int year, int month, int otMinutes, Instant occurredAt) {}
