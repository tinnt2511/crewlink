package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EventRsvpRepository extends JpaRepository<EventRsvp, UUID> {
	Optional<EventRsvp> findByEventIdAndOccurrenceKeyAndEmployeeId(UUID eventId, Instant occurrenceKey, UUID employeeId);
	List<EventRsvp> findByEventIdAndOccurrenceKeyOrderByCreatedAt(UUID eventId, Instant occurrenceKey);
	List<EventRsvp> findByEventIdInAndOccurrenceKeyBetween(Collection<UUID> eventIds, Instant from, Instant to);
	List<EventRsvp> findByEventIdAndOccurrenceKeyGreaterThanEqual(UUID eventId, Instant from);
	long countByEventIdAndOccurrenceKeyAndStatusAndEmployeeIdNot(UUID eventId, Instant occurrenceKey, String status, UUID employeeId);
	void deleteByEventIdAndOccurrenceKeyGreaterThanEqual(UUID eventId, Instant from);
	void deleteByEventIdInAndEmployeeIdAndOccurrenceKeyGreaterThanEqual(Collection<UUID> eventIds, UUID employeeId, Instant from);
}
