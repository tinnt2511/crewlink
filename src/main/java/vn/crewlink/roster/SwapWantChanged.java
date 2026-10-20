package vn.crewlink.roster;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Nhân viên muốn nhận ô ca {@code slotId} ({@code active=false} nghĩa là rút nguyện vọng). */
public record SwapWantChanged(UUID tenantId, UUID employeeId, UUID slotId, LocalDate workDate, boolean active,
		Instant occurredAt) {}
