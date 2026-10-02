package vn.crewlink.iam.internal.auth;

import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface MfaCredentialRepository extends JpaRepository<MfaCredential, UUID> {
	Optional<MfaCredential> findByUserId(UUID userId);
	boolean existsByUserIdAndEnabledTrue(UUID userId);
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<MfaCredential> findWithLockByUserId(UUID userId);
}
