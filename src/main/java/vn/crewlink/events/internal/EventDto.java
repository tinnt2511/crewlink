package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Dùng cho cả tạo mới và sửa cả chuỗi; khi sửa, {@code audience} và {@code groupId} được giữ nguyên. */
record EventRequest(@NotBlank @Size(max = 255) String title, @Size(max = 4000) String description, @NotBlank String type,
		@NotBlank String audience, UUID groupId, @NotNull Instant startAt, @NotNull Instant endAt,
		@Size(max = 255) String location, @Size(max = 500) String onlineLink, @Size(max = 255) String recurrenceRule,
		Integer maxAttendees, Integer reminderMinutes, List<UUID> inviteeIds) {}
record OccurrenceChangeRequest(@NotNull Instant originalStart, boolean cancelled, Instant newStart, Instant newEnd) {}
record RsvpRequest(@NotNull Instant occurrenceKey, @NotBlank String status) {}
record AttendanceRequest(@NotNull Instant occurrenceKey, @NotNull UUID employeeId, boolean present) {}

record EventView(UUID id, UUID groupId, String groupName, String audience, String title, String description, String type,
		Instant startAt, Instant endAt, String location, String onlineLink, String recurrenceRule, Integer maxAttendees,
		Integer reminderMinutes, String status, UUID createdBy, List<UUID> inviteeIds, boolean canManage) {}
/**
 * Một buổi trên lịch. {@code occurrenceKey} là giờ bắt đầu gốc, dùng khi trả lời tham dự / dời / huỷ buổi;
 * {@code startAt}/{@code endAt} là giờ thật sau khi dời.
 */
record OccurrenceView(UUID eventId, Instant occurrenceKey, Instant startAt, Instant endAt, String title, String type,
		String audience, UUID groupId, String groupName, String location, String onlineLink, boolean recurring, boolean moved,
		String myRsvp, boolean checkedIn, long goingCount, Integer maxAttendees, boolean canManage) {}
/** {@code code}: mã nhân viên, dùng khi xuất danh sách. */
record AttendeeView(UUID employeeId, String code, String fullName, String status, boolean checkedIn) {}
/** {@code conflicts}: các buổi khác bạn đã nhận tham dự trùng giờ, chỉ để cảnh báo, không chặn. */
record RsvpResult(String status, List<OccurrenceView> conflicts) {}
