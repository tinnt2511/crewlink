package vn.crewlink.integration.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "webhook_subscriptions")
class WebhookSubscription extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private String eventType;
	@Column(nullable = false, length = 1000) private String targetUrl;
	@Column(nullable = false) private String secretHash;
	@Column(nullable = false, columnDefinition = "TEXT") private String encryptedSecret;
	@Column(nullable = false) private boolean enabled = true;
	protected WebhookSubscription() {}
	WebhookSubscription(UUID tenantId, String eventType, String targetUrl, String secretHash, String encryptedSecret) {
		this.tenantId = tenantId; this.eventType = eventType; this.targetUrl = targetUrl;
		this.secretHash = secretHash; this.encryptedSecret = encryptedSecret;
	}
	void disable() { enabled = false; }
	public UUID getTenantId() { return tenantId; }
	public String getEventType() { return eventType; }
	public String getTargetUrl() { return targetUrl; }
	public String getEncryptedSecret() { return encryptedSecret; }
	public boolean isEnabled() { return enabled; }
}
