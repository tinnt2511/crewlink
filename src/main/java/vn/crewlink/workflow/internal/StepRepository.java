package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface StepRepository extends JpaRepository<ApprovalStep, UUID> {
	List<ApprovalStep> findByFlowIdOrderByStepOrder(UUID flowId);
	Optional<ApprovalStep> findByFlowIdAndStepOrder(UUID flowId, int order);
	long countByFlowId(UUID flowId);
}
