package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface DecisionRepository extends JpaRepository<ApprovalDecision, UUID> {
	List<ApprovalDecision> findByRequestIdOrderByStepOrder(UUID requestId);
}
