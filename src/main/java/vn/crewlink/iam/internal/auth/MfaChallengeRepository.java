package vn.crewlink.iam.internal.auth;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface MfaChallengeRepository extends JpaRepository<MfaChallenge, java.util.UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<MfaChallenge> findByTokenHash(String tokenHash);
}
