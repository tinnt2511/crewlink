package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface CalendarEventRepository extends JpaRepository<CalendarEvent, UUID> {
	Optional<CalendarEvent> findByIdAndTenantId(UUID id, UUID tenantId);

	List<CalendarEvent> findByTenantIdAndGroupIdAndStatus(UUID tenantId, UUID groupId, String status);

	/** Sự kiện có thể giao với khoảng [from, to): toàn công ty hoặc thuộc các nhóm cho trước; chuỗi lặp luôn là ứng viên. */
	@Query("""
			select e from CalendarEvent e
			where e.tenantId = :tenantId and e.status = 'SCHEDULED'
			  and (e.groupId is null or e.groupId in :groupIds)
			  and e.startAt < :to and (e.recurrenceRule is not null or e.endAt > :from)
			""")
	List<CalendarEvent> findCandidates(@Param("tenantId") UUID tenantId, @Param("groupIds") Collection<UUID> groupIds,
			@Param("from") Instant from, @Param("to") Instant to);

	@Query("""
			select e from CalendarEvent e
			where e.tenantId = :tenantId and e.groupId = :groupId and e.status = 'SCHEDULED'
			  and e.startAt < :to and (e.recurrenceRule is not null or e.endAt > :from)
			""")
	List<CalendarEvent> findGroupCandidates(@Param("tenantId") UUID tenantId, @Param("groupId") UUID groupId,
			@Param("from") Instant from, @Param("to") Instant to);

	/** Mọi tenant: sự kiện còn hiệu lực có bật nhắc lịch, dùng cho job nhắc. */
	@Query("""
			select e from CalendarEvent e
			where e.status = 'SCHEDULED' and e.reminderMinutes is not null
			  and e.startAt < :horizon and (e.recurrenceRule is not null or e.endAt > :now)
			""")
	List<CalendarEvent> findReminderCandidates(@Param("now") Instant now, @Param("horizon") Instant horizon);
}
