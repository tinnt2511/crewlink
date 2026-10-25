package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EventOverrideRepository extends JpaRepository<EventOverride, UUID> {
	Optional<EventOverride> findByEventIdAndOriginalStart(UUID eventId, Instant originalStart);
	List<EventOverride> findByEventIdIn(Collection<UUID> eventIds);
	void deleteByEventId(UUID eventId);
}
