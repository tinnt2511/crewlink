package vn.crewlink.iam.internal.auth;

import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface SsoExchangeCodeRepository extends JpaRepository<SsoExchangeCode, UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<SsoExchangeCode> findByTokenHash(String tokenHash);
}
