package vn.crewlink.roster;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/** Ô ca trên dây chuyền và toàn bộ người được xếp hiện tại (consumer thay thế cả tập cạnh ROSTERED). */
public record ShiftSlotChanged(UUID tenantId, UUID slotId, UUID lineId, LocalDate workDate, Instant startAt,
		Instant endAt, Set<UUID> memberIds, Instant occurredAt) {}
