package vn.crewlink.iam.internal.auth;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "mfa_credentials")
class MfaCredential extends BaseEntity {
	@Column(name = "user_id", nullable = false, unique = true, updatable = false)
	private UUID userId;
	@Column(name = "secret_enc", nullable = false)
	private String secretEnc;
	@Column(nullable = false)
	private boolean enabled;
	@Column(name = "pending_expires_at")
	private Instant pendingExpiresAt;
	@Column(name = "last_verified_step", nullable = false)
	private long lastVerifiedStep = -1;
	protected MfaCredential() {}
	MfaCredential(UUID userId, String secretEnc, Instant pendingExpiresAt) {
		this.userId = userId; beginSetup(secretEnc, pendingExpiresAt);
	}
	void beginSetup(String encrypted, Instant expiresAt) {
		secretEnc = encrypted; pendingExpiresAt = expiresAt; enabled = false; lastVerifiedStep = -1;
	}
	void enable(long step) { enabled = true; pendingExpiresAt = null; lastVerifiedStep = step; }
	void accept(long step) { lastVerifiedStep = step; }
	void disable() { enabled = false; pendingExpiresAt = null; secretEnc = "disabled"; lastVerifiedStep = -1; }
	public UUID getUserId() { return userId; }
	public String getSecretEnc() { return secretEnc; }
	public boolean isEnabled() { return enabled; }
	public Instant getPendingExpiresAt() { return pendingExpiresAt; }
	public long getLastVerifiedStep() { return lastVerifiedStep; }
}
