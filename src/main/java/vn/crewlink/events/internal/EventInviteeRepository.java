package vn.crewlink.events.internal;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EventInviteeRepository extends JpaRepository<EventInvitee, UUID> {
	List<EventInvitee> findByEventId(UUID eventId);
	List<EventInvitee> findByEventIdIn(Collection<UUID> eventIds);
	boolean existsByEventIdAndEmployeeId(UUID eventId, UUID employeeId);
	void deleteByEventId(UUID eventId);
	void deleteByEventIdInAndEmployeeId(Collection<UUID> eventIds, UUID employeeId);
}
