package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.UUID;

record DecisionResponse(UUID id, UUID requestId, int stepOrder, UUID approverUserId,
		UUID actorUserId, UUID delegationId, String decision, String comment,
		Instant decidedAt, Instant createdAt) {}
