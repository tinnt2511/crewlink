package vn.crewlink.audit.internal;

import java.time.Instant;
import java.util.UUID;

record AuditEntryView(UUID id, UUID tenantId, String aggregateType, UUID aggregateId,
		String action, String changedFields, UUID actorUserId, Instant occurredAt) {}
