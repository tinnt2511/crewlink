package vn.crewlink.iam.internal.auth;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "external_identities")
class ExternalIdentity extends BaseEntity {
	@Column(name = "user_id", nullable = false, updatable = false)
	private UUID userId;
	@Column(nullable = false, updatable = false, length = 500)
	private String issuer;
	@Column(nullable = false, updatable = false, length = 255)
	private String subject;
	protected ExternalIdentity() {}
	ExternalIdentity(UUID userId, String issuer, String subject) {
		this.userId = userId; this.issuer = issuer; this.subject = subject;
	}
	public UUID getUserId() { return userId; }
	public String getIssuer() { return issuer; }
	public String getSubject() { return subject; }
}
