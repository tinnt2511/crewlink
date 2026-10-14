package vn.crewlink.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Phát khi khiếu nại công được gửi ({@code SUBMITTED}) hoặc xử lý ({@code ACCEPTED}, {@code REJECTED}); không mang lý do. */
public record TimesheetDisputeChanged(UUID tenantId, UUID disputeId, UUID orgUnitId, UUID employeeId, LocalDate workDate,
		String action, Instant occurredAt) {}
