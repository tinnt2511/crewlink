package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Gợi ý nhóm. {@code reasons}: {@code UNIT} (cùng đơn vị), {@code GROUP} (cùng nhóm khác), {@code EVENT} (hay cùng tham dự)
 * hoặc {@code POPULAR} (nhóm đông thành viên, khi chưa đủ dữ liệu quan hệ). {@code knownNames}: tối đa 3 người quen trong nhóm.
 */
record GroupSuggestion(UUID groupId, String name, String description, String type, int memberCount, int knownCount,
		List<String> knownNames, List<String> reasons) {}

/** Gợi ý một buổi sự kiện chưa trả lời. {@code reasons}: như gợi ý nhóm, hoặc {@code UPCOMING} (sắp diễn ra). */
record EventSuggestion(UUID eventId, Instant occurrenceKey, Instant startAt, Instant endAt, String title, String type, String audience,
		String groupName, long goingCount, Integer maxAttendees, int knownCount, List<String> knownNames, List<String> reasons) {}

/** Người hay cùng nhận tham dự sự kiện với mình; {@code sharedEvents} là số sự kiện chung. */
record CoAttendee(UUID employeeId, String fullName, long sharedEvents) {}
