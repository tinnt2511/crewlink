package vn.crewlink.leave.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SubmitLeaveRequest(@NotBlank String kind, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
		Integer requestedMinutes, @NotBlank @Size(max = 2000) String reason,
		/** Tạo thay nhân viên này (cần LEAVE_REQUEST_ON_BEHALF); bỏ trống thì đơn của chính người gọi. */
		UUID employeeId) {}
record LeaveView(UUID id, UUID employeeId, String kind, LocalDate startDate, LocalDate endDate,
		Integer requestedMinutes, String reason, String status, UUID approvalRequestId) {}
record LeaveBalanceView(int year, int annualDays, int seniorityDays, int carriedDays, int usedDays,
		int pendingDays, int remainingDays) {}
