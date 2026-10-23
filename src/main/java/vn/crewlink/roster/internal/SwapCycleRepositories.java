package vn.crewlink.roster.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SwapCycleProposalRepository extends JpaRepository<SwapCycleProposal, UUID> {
	Optional<SwapCycleProposal> findByIdAndTenantId(UUID id, UUID tenantId);
	List<SwapCycleProposal> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
interface SwapCycleStepRepository extends JpaRepository<SwapCycleStepEntity, UUID> {
	List<SwapCycleStepEntity> findByCycleIdOrderBySequenceNo(UUID cycleId);
}
interface SwapCycleParticipantRepository extends JpaRepository<SwapCycleParticipant, UUID> {
	List<SwapCycleParticipant> findByCycleIdOrderByEmployeeId(UUID cycleId);
	Optional<SwapCycleParticipant> findByCycleIdAndEmployeeId(UUID cycleId, UUID employeeId);
}
