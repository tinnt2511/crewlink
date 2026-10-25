package vn.crewlink.workflow.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RequestRepository extends JpaRepository<ApprovalRequest, UUID> {
	Optional<ApprovalRequest> findByIdAndTenantId(UUID id, UUID tenantId);
	List<ApprovalRequest> findByTenantIdOrderByCreatedAtDesc(UUID tenantId);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM ApprovalRequest r WHERE r.id = :id")
	Optional<ApprovalRequest> lockById(@Param("id") UUID id);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT r FROM ApprovalRequest r WHERE r.id = :id AND r.tenantId = :tenantId")
	Optional<ApprovalRequest> lockByIdAndTenantId(@Param("id") UUID id, @Param("tenantId") UUID tenantId);
}
