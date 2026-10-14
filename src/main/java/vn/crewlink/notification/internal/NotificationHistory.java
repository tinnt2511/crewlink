package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "notification_history")
class NotificationHistory extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "message_id", nullable = false)
	private UUID messageId;

	@Column(name = "recipient_user_id", nullable = false)
	private UUID recipientUserId;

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
	@Column(name = "channels_result", nullable = false, columnDefinition = "jsonb")
	private Map<String, Object> channelsResult;

	@Column(name = "idempotency_key", length = 255)
	private String idempotencyKey;

	@Column(nullable = false, length = 30)
	private String status;

	@Column(name = "read_at")
	private Instant readAt;

	@Column(name = "processed_at", nullable = false)
	private Instant processedAt;

	protected NotificationHistory() {
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public UUID getMessageId() {
		return messageId;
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

	public Map<String, Object> getChannelsResult() {
		return channelsResult;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public Instant getReadAt() {
		return readAt;
	}

	public Instant getProcessedAt() {
		return processedAt;
	}
}
