package vn.crewlink.workflow.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Người duyệt từng cấp của một request. Với request ORG_TREE: {@code approverUserId} là người được giao theo cây,
 * {@code assigneeUserId} là người thực sự nhận việc, {@code delegationId} khác null khi người nhận việc duyệt thay.
 */
record RequestChainResponse(String approverSource, List<Step> steps, List<Escalation> escalations) {
	record Step(int stepOrder, UUID orgUnitId, UUID approverUserId, UUID assigneeUserId, UUID delegationId,
			Instant assignedAt, Instant escalatedAt) {}
	record Escalation(int fromStep, int toStep, UUID fromAssigneeUserId, UUID toAssigneeUserId, Instant escalatedAt) {}
}
