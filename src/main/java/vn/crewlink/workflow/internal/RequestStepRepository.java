package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RequestStepRepository extends JpaRepository<ApprovalRequestStep, UUID> {
	List<ApprovalRequestStep> findByRequestIdOrderByStepOrder(UUID requestId);
	Optional<ApprovalRequestStep> findByRequestIdAndStepOrder(UUID requestId, int stepOrder);
	long countByRequestId(UUID requestId);
}
