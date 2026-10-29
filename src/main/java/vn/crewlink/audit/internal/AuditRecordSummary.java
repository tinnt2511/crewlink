package vn.crewlink.audit.internal;

import java.time.Instant;
import java.util.UUID;

record AuditRecordSummary(UUID aggregateId, long changeCount, Instant lastOccurredAt, String lastAction, String label) {}
