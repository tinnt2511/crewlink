package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.events.EventCalendarQuery;

/** Cài đặt {@link EventCalendarQuery} bằng chính hàm dựng lịch của {@link EventService}. */
@Service
class EventCalendarQueryAdapter implements EventCalendarQuery {
	private final EventService service;

	EventCalendarQueryAdapter(EventService service) { this.service = service; }

	@Override
	@Transactional(readOnly = true)
	public List<UpcomingOccurrence> upcomingUnanswered(UUID tenantId, UUID employeeId, Instant from, Instant to) {
		Instant now = Instant.now();
		Set<UUID> seen = new HashSet<>();
		List<UpcomingOccurrence> result = new ArrayList<>();
		// calendarFor trả theo giờ bắt đầu tăng dần nên buổi đầu tiên gặp của mỗi sự kiện là buổi gần nhất. Đã trả lời buổi gần nhất
		// (vd. họp tuần nào cũng đi) thì bỏ cả sự kiện: gợi ý dành cho sự kiện người dùng chưa để ý tới.
		for (OccurrenceView o : service.calendarFor(tenantId, employeeId, from, to)) {
			if (!o.startAt().isAfter(now) || !seen.add(o.eventId()) || o.myRsvp() != null) continue;
			result.add(new UpcomingOccurrence(o.eventId(), o.occurrenceKey(), o.startAt(), o.endAt(), o.title(), o.type(),
					o.audience(), o.groupId(), o.groupName(), o.goingCount(), o.maxAttendees()));
		}
		return result;
	}
}
