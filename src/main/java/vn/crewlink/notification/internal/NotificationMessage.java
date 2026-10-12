package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "notification_message")
class NotificationMessage extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "recipient_user_id", nullable = false)
	private UUID recipientUserId;

	@Column(name = "template_id", nullable = false)
	private UUID templateId;

	@Column(name = "template_code", nullable = false, length = 100)
	private String templateCode;

	@Column(nullable = false, length = 500)
	private String title;

	@Column(nullable = false)
	private String body;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(columnDefinition = "jsonb")
	private Map<String, String> data;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private List<String> channels;

	@Column(nullable = false, length = 30)
	private String status;

	@Column(name = "idempotency_key", length = 255)
	private String idempotencyKey;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "scheduled_at")
	private Instant scheduledAt;

	@Column(name = "next_attempt_at")
	private Instant nextAttemptAt;

	protected NotificationMessage() {
	}

	NotificationMessage(UUID tenantId, UUID recipientUserId, UUID templateId, String templateCode, String title,
			String body, Map<String, String> data, List<String> channels, String status, String idempotencyKey,
			Instant scheduledAt, Instant nextAttemptAt) {
		this.tenantId = tenantId;
		this.recipientUserId = recipientUserId;
		this.templateId = templateId;
		this.templateCode = templateCode;
		this.title = title;
		this.body = body;
		this.data = data;
		this.channels = channels;
		this.status = status;
		this.idempotencyKey = idempotencyKey;
		this.attemptCount = 0;
		this.scheduledAt = scheduledAt;
		this.nextAttemptAt = nextAttemptAt;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public UUID getRecipientUserId() {
		return recipientUserId;
	}

	public String getTemplateCode() {
		return templateCode;
	}

	public String getTitle() {
		return title;
	}

	public String getBody() {
		return body;
	}

	public Map<String, String> getData() {
		return data;
	}

	public List<String> getChannels() {
		return channels;
	}

	public String getStatus() {
		return status;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	public Instant getScheduledAt() {
		return scheduledAt;
	}

	public Instant getNextAttemptAt() {
		return nextAttemptAt;
	}
}
