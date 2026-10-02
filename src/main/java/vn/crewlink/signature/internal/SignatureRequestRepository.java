package vn.crewlink.signature.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

interface SignatureRequestRepository extends JpaRepository<SignatureRequest, UUID> {
	Optional<SignatureRequest> findByIdAndTenantId(UUID id, UUID tenantId);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@org.springframework.data.jpa.repository.Query("select s from SignatureRequest s where s.id = :id and s.tenantId = :tenantId")
	Optional<SignatureRequest> lockByIdAndTenantId(UUID id, UUID tenantId);
}
