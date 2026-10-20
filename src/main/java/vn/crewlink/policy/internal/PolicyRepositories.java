package vn.crewlink.policy.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PolicyRepository extends JpaRepository<Policy, UUID> {
	Optional<Policy> findByIdAndTenantId(UUID id, UUID tenantId);
	List<Policy> findByTenantIdOrderByTypeAscNameAsc(UUID tenantId);
	List<Policy> findByTenantIdAndTypeOrderByName(UUID tenantId, String type);
}
interface PolicyAssignmentRepository extends JpaRepository<PolicyAssignment, UUID> {
	List<PolicyAssignment> findByPolicyIdOrderByEffectiveFrom(UUID policyId);
	Optional<PolicyAssignment> findByIdAndPolicyIdAndTenantId(UUID id, UUID policyId, UUID tenantId);
}
