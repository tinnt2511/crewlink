package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface FlowRepository extends JpaRepository<ApprovalFlow, UUID> {
	Optional<ApprovalFlow> findByIdAndTenantId(UUID id, UUID tenantId);
	Optional<ApprovalFlow> findTopByTenantIdAndDocumentTypeOrderByVersionDesc(UUID tenantId, String documentType);
	Optional<ApprovalFlow> findByTenantIdAndDocumentTypeAndEffectiveToIsNullAndEffectiveFromIsNotNull(
			UUID tenantId, String documentType);
	List<ApprovalFlow> findByTenantIdOrderByDocumentTypeAscVersionDesc(UUID tenantId);
	@Query("SELECT f FROM ApprovalFlow f WHERE f.tenantId = :tenantId AND f.documentType = :type "
			+ "AND f.effectiveFrom <= :date AND (f.effectiveTo IS NULL OR f.effectiveTo > :date)")
	Optional<ApprovalFlow> effective(@Param("tenantId") UUID tenantId, @Param("type") String type,
			@Param("date") LocalDate date);
}
