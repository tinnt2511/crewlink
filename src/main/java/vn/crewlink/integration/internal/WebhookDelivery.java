package vn.crewlink.integration.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "webhook_deliveries")
class WebhookDelivery extends BaseEntity {
	@Column(nullable = false) private UUID subscriptionId;
	@Column(nullable = false) private UUID eventId;
	@Column(nullable = false, columnDefinition = "TEXT") private String payload;
	@Column(nullable = false) private int attempts;
	@Column(nullable = false) private String status = "PENDING";
	@Column(nullable = false) private Instant nextAttemptAt = Instant.now();
	private String lastError;
	protected WebhookDelivery() {}
	WebhookDelivery(UUID subscriptionId, UUID eventId, String payload) {
		this.subscriptionId = subscriptionId; this.eventId = eventId; this.payload = payload;
	}
	void succeed() { status = "DELIVERED"; attempts++; lastError = null; }
	void fail(String error) {
		attempts++; lastError = error.length() > 500 ? error.substring(0, 500) : error;
		if (attempts >= 8) status = "FAILED";
		else nextAttemptAt = Instant.now().plusSeconds(Math.min(3600, 1L << attempts));
	}
	public UUID getSubscriptionId() { return subscriptionId; }
	public UUID getEventId() { return eventId; }
	public String getPayload() { return payload; }
	public int getAttempts() { return attempts; }
	public String getStatus() { return status; }
}
