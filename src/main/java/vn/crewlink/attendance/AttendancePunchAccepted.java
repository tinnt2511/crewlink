package vn.crewlink.attendance;

import java.time.Instant;
import java.util.UUID;

/** Chỉ công bố mã định danh để webhook không lộ vị trí GPS hoặc thông tin nhân sự. */
public record AttendancePunchAccepted(UUID tenantId, UUID punchId, UUID employeeId, Instant occurredAt) {}
