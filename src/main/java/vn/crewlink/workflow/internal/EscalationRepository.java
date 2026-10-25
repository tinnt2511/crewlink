package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EscalationRepository extends JpaRepository<ApprovalEscalation, UUID> {
	List<ApprovalEscalation> findByRequestIdOrderByFromStep(UUID requestId);
}
