package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record ShiftRequest(@NotBlank @Pattern(regexp = "[A-Z0-9_]{2,80}", message = "Mã ca chỉ gồm chữ in hoa, số và dấu gạch dưới (vd: CA_SANG)") String code,
		@NotBlank String name, @NotBlank @Pattern(regexp = "FIXED|ROTATING") String mode,
		@NotNull LocalTime shiftStart, @NotNull LocalTime shiftEnd,
		@Min(0) @Max(240) Integer breakMinutes, @Min(0) @Max(120) Integer toleranceMinutes) {}
record ShiftView(UUID id, UUID tenantId, String code, String name, String mode,
		LocalTime shiftStart, LocalTime shiftEnd, int breakMinutes, int toleranceMinutes, boolean active) {}
record ShiftActiveRequest(@NotNull Boolean active) {}
record ScheduleRequest(@NotNull UUID employeeId, @NotNull LocalDate from,
		@NotNull LocalDate to, @NotEmpty @Size(max = 31) List<UUID> shiftPatternIds) {}
record ScheduleView(UUID id, UUID tenantId, UUID employeeId, UUID workSiteId,
		UUID shiftPatternId, LocalDate workDate) {}
record GpsPunchRequest(@NotNull UUID workSiteId, @NotBlank String eventId,
		@NotBlank @Pattern(regexp = "IN|OUT") String direction,
		@NotNull BigDecimal latitude, @NotNull BigDecimal longitude,
		@Pattern(regexp = "[A-Za-z0-9._:-]{8,100}") String deviceId) {}
/** Chấm công trên web: không gửi vị trí; employeeId trống là tự chấm, khác bản thân là chấm hộ; workSiteId trống thì lấy công trình điều động hiệu lực. */
record WebPunchRequest(UUID employeeId, UUID workSiteId, @NotBlank @Pattern(regexp = "IN|OUT") String direction,
		@NotBlank @Pattern(regexp = "[A-Za-z0-9._:-]{1,150}") String eventId,
		@Pattern(regexp = "[A-Za-z0-9._:-]{8,100}") String deviceId) {}
record PunchView(UUID id, UUID tenantId, UUID employeeId, UUID workSiteId,
		String source, String direction, String externalEventId, Instant occurredAt,
		BigDecimal latitude, BigDecimal longitude, UUID actorUserId) {}
record ExplanationRequest(@NotNull LocalDate workDate, @NotBlank @Size(max = 2000) String reason,
		/** Tạo thay nhân viên này (cần ATTENDANCE_EXPLAIN_ON_BEHALF); bỏ trống thì giải trình của chính người gọi. */
		UUID employeeId) {}
record ExplanationView(UUID id, UUID tenantId, UUID employeeId, LocalDate workDate,
		String reason, String status, UUID approvalRequestId) {}
record CloseMonthRequest(@Min(2000) @Max(2100) int year, @Min(1) @Max(12) int month) {}
record MonthClosureView(UUID id, UUID tenantId, int year, int month,
		UUID closedBy, Instant closedAt, int punchCount) {}
record MonthLineView(UUID id, UUID closureId, UUID employeeId,
		int workedMinutes, int daysPresent, int explanationDays, int lateMinutes, int earlyMinutes, int nightMinutes,
		int otWeekdayMinutes, int otRestMinutes, int otHolidayMinutes, BigDecimal paidLeaveDays, int absentDays) {}
record DailyView(UUID employeeId, String employeeCode, String employeeName, LocalDate workDate, UUID shiftPatternId,
		String dayType, String status, String workCode, Instant firstIn, Instant lastOut, int workedMinutes,
		int lateMinutes, int earlyMinutes, int nightMinutes, int otWeekdayMinutes, int otRestMinutes,
		int otHolidayMinutes, BigDecimal paidUnits, List<String> anomalies) {}
record RecalculateRequest(@NotNull LocalDate from, @NotNull LocalDate to, UUID employeeId) {}
record RecalculateResult(int days, int skippedClosedDays) {}
record ManualPunchRequest(@NotNull UUID employeeId, @NotBlank @Pattern(regexp = "IN|OUT") String direction,
		@NotNull Instant occurredAt, @NotBlank @Size(min = 5, max = 500) String reason) {}
record CorrectPunchRequest(@Pattern(regexp = "IN|OUT") String direction, @NotNull Instant occurredAt,
		@NotBlank @Size(min = 5, max = 500) String reason) {}
record VoidPunchRequest(@NotBlank @Size(min = 5, max = 500) String reason) {}
record AdjustmentView(String kind, UUID punchId, UUID replacesPunchId, UUID employeeId, String direction, Instant occurredAt,
		String reason, UUID byUserId, Instant at) {}
record WifiRequest(@NotBlank @Pattern(regexp = "(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}") String bssid, @Size(max = 64) String ssid) {}
record WifiView(UUID id, UUID workSiteId, String bssid, String ssid) {}
record WifiPunchRequest(@NotBlank String eventId, @NotBlank @Pattern(regexp = "IN|OUT") String direction,
		@NotBlank @Pattern(regexp = "(?i)([0-9a-f]{2}[:-]){5}[0-9a-f]{2}") String bssid,
		@Pattern(regexp = "[A-Za-z0-9._:-]{8,100}") String deviceId) {}
record QrPunchRequest(@NotBlank @Size(max = 200) String token, @NotBlank String eventId, @NotBlank @Pattern(regexp = "IN|OUT") String direction,
		@Pattern(regexp = "[A-Za-z0-9._:-]{8,100}") String deviceId) {}
record KioskRequest(@NotBlank @Size(max = 255) String name, @NotNull UUID workSiteId) {}
record KioskUpdate(@NotBlank @Size(max = 255) String name, boolean enabled) {}
record KioskView(UUID id, UUID workSiteId, String name, boolean enabled, int keyVersion, boolean online, Instant lastSeenAt) {}
record KioskWithKey(KioskView kiosk, String key) {}
record KioskQr(String token, int secondsLeft, int windowSeconds, String kioskName) {}
