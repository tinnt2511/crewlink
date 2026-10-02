package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

record DelegationResponse(UUID id, UUID tenantId, UUID principalUserId, UUID delegateUserId,
		LocalDate effectiveFrom, LocalDate effectiveTo, String reason, Instant revokedAt,
		Instant createdAt) {}
