package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

record FlowResponse(UUID id, UUID tenantId, String documentType, int version, String status,
		LocalDate effectiveFrom, LocalDate effectiveTo, List<UUID> approverUserIds,
		String approverSource, Integer orgLevels, String onGraphFailure, Integer escalateAfterHours,
		Instant createdAt, Instant updatedAt) {}
