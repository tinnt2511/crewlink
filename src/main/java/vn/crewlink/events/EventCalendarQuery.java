package vn.crewlink.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Lịch của người đang đăng nhập cho module khác (gợi ý sự kiện ở module {@code graph}). Dùng đúng quy tắc
 * "ai xem được sự kiện nào" của trang lịch, nên không gợi ý sự kiện người dùng không được phép thấy.
 */
public interface EventCalendarQuery {
	/** Buổi gần nhất của mỗi sự kiện trong {@code [from, to)} mà người này xem được, chưa trả lời và chưa bắt đầu. */
	List<UpcomingOccurrence> upcomingUnanswered(UUID tenantId, UUID employeeId, Instant from, Instant to);

	record UpcomingOccurrence(UUID eventId, Instant occurrenceKey, Instant startAt, Instant endAt, String title, String type,
			String audience, UUID groupId, String groupName, long goingCount, Integer maxAttendees) {}
}
