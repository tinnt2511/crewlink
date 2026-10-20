package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface DelegationRepository extends JpaRepository<ApprovalDelegation, UUID> {
	Optional<ApprovalDelegation> findByIdAndTenantIdAndPrincipalUserId(UUID id, UUID tenantId, UUID principalUserId);
	List<ApprovalDelegation> findByTenantIdAndPrincipalUserIdOrderByEffectiveFromDesc(UUID tenantId, UUID principalUserId);
	@Query("SELECT d FROM ApprovalDelegation d WHERE d.tenantId = :tenantId "
			+ "AND d.principalUserId = :principal AND d.delegateUserId = :delegate "
			+ "AND d.revokedAt IS NULL AND d.effectiveFrom <= :date "
			+ "AND (d.effectiveTo IS NULL OR d.effectiveTo > :date)")
	Optional<ApprovalDelegation> active(@Param("tenantId") UUID tenantId,
			@Param("principal") UUID principal, @Param("delegate") UUID delegate,
			@Param("date") LocalDate date);

	@Query("SELECT d FROM ApprovalDelegation d WHERE d.tenantId = :tenantId "
			+ "AND d.principalUserId = :principal AND d.revokedAt IS NULL "
			+ "AND d.effectiveFrom <= :date AND (d.effectiveTo IS NULL OR d.effectiveTo > :date)")
	List<ApprovalDelegation> activeForPrincipal(@Param("tenantId") UUID tenantId,
			@Param("principal") UUID principal, @Param("date") LocalDate date);
}
