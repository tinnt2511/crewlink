package vn.crewlink.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** HR thêm/hủy/sửa log chấm công của nhân viên (action: ADDED, VOIDED, CORRECTED); không mang lý do. */
public record AttendancePunchAdjusted(UUID tenantId, UUID employeeId, LocalDate workDate, String action, Instant occurredAt) {}
