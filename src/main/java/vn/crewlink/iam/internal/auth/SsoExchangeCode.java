package vn.crewlink.iam.internal.auth;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "sso_exchange_codes")
class SsoExchangeCode extends BaseEntity {
	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;
	@Column(name = "token_hash", nullable = false, unique = true, updatable = false, length = 64)
	private String tokenHash;
	@Column(name = "expires_at", nullable = false, updatable = false)
	private Instant expiresAt;
	@Column(name = "used_at")
	private Instant usedAt;
	protected SsoExchangeCode() {}
	SsoExchangeCode(UUID userId, String tokenHash, Instant expiresAt) {
		this.userId = userId; this.tokenHash = tokenHash; this.expiresAt = expiresAt;
	}
	void use() { usedAt = Instant.now(); }
	public UUID getUserId() { return userId; }
	public String getTokenHash() { return tokenHash; }
	public Instant getExpiresAt() { return expiresAt; }
	public Instant getUsedAt() { return usedAt; }
}
