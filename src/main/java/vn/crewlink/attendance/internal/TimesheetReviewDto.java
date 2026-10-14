package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record ConfirmRequest(@Size(max = 500) String onBehalfReason) {}
record ReturnRequest(@NotBlank @Size(max = 500) String reason) {}
record DisputeRequest(@NotNull LocalDate workDate, @NotBlank @Size(max = 2000) String reason) {}
record ResolveDisputeRequest(@NotBlank @Pattern(regexp = "ACCEPTED|REJECTED") String outcome, @NotBlank @Size(max = 1000) String note) {}
record ReviewView(UUID orgUnitId, String orgUnitName, int year, int month, String status, int memberCount,
		int anomalyCount, int openDisputes, Instant teamConfirmedAt, Instant managerConfirmedAt, Instant disputeUntil,
		String returnReason, boolean canTeamConfirm, boolean canManagerConfirm) {}
record DisputeView(UUID id, UUID orgUnitId, UUID employeeId, String employeeCode, String employeeName, LocalDate workDate,
		String reason, String status, String resolutionNote, Instant resolvedAt) {}
