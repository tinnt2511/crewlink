package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "notifications")
class Notification extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "user_id", nullable = false) private UUID userId;
	@Column(nullable = false, length = 40) private String type;
	@Column(nullable = false, length = 200) private String title;
	@Column(nullable = false, length = 1000) private String body;
	@Column(length = 300) private String link;
	@Column(name = "dedupe_key", nullable = false, length = 200) private String dedupeKey;
	@Column(name = "read_at") private Instant readAt;
	protected Notification() {}
	Notification(UUID tenantId, UUID userId, String type, String title, String body, String link, String dedupeKey) {
		this.tenantId = tenantId; this.userId = userId; this.type = type; this.title = title; this.body = body;
		this.link = link; this.dedupeKey = dedupeKey;
	}
	void markRead() { if (readAt == null) readAt = Instant.now(); }
	UUID getTenantId() { return tenantId; }
	UUID getUserId() { return userId; }
	String getType() { return type; }
	String getTitle() { return title; }
	String getBody() { return body; }
	String getLink() { return link; }
	Instant getReadAt() { return readAt; }
}

@Entity
@Table(name = "notification_deliveries")
class NotificationDelivery extends BaseEntity {
	/** Khoảng chờ giữa các lần thử (phút); hết danh sách thì đánh dấu FAILED để không thử mãi. */
	private static final int[] BACKOFF_MINUTES = { 1, 5, 15, 60, 240 };
	@Column(name = "notification_id", nullable = false) private UUID notificationId;
	@Column(nullable = false, length = 10) private String channel;
	@Column(nullable = false, length = 10) private String status = "PENDING";
	@Column(nullable = false) private int attempts;
	@Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt = Instant.now();
	@Column(name = "last_error", length = 500) private String lastError;
	protected NotificationDelivery() {}
	NotificationDelivery(UUID notificationId, String channel) { this.notificationId = notificationId; this.channel = channel; }
	void sent() { status = "SENT"; attempts++; lastError = null; }
	void failed(String error) {
		attempts++; lastError = error == null ? null : error.substring(0, Math.min(500, error.length()));
		if (attempts >= BACKOFF_MINUTES.length) status = "FAILED";
		else nextAttemptAt = Instant.now().plusSeconds(BACKOFF_MINUTES[attempts - 1] * 60L);
	}
	UUID getNotificationId() { return notificationId; }
	String getChannel() { return channel; }
	String getStatus() { return status; }
	int getAttempts() { return attempts; }
	String getLastError() { return lastError; }
}

@Entity
@Table(name = "notification_preferences")
class NotificationPreference extends BaseEntity {
	@Column(name = "user_id", nullable = false) private UUID userId;
	@Column(name = "email_enabled", nullable = false) private boolean email = true;
	@Column(name = "zns_enabled", nullable = false) private boolean zns = true;
	@Column(name = "push_enabled", nullable = false) private boolean push = true;
	protected NotificationPreference() {}
	NotificationPreference(UUID userId) { this.userId = userId; }
	void update(boolean email, boolean zns, boolean push) { this.email = email; this.zns = zns; this.push = push; }
	boolean allows(String channel) {
		return switch (channel) { case "EMAIL" -> email; case "ZNS" -> zns; default -> push; };
	}
	boolean isEmail() { return email; }
	boolean isZns() { return zns; }
	boolean isPush() { return push; }
}

@Entity
@Table(name = "notification_devices")
class NotificationDevice extends BaseEntity {
	@Column(name = "user_id", nullable = false) private UUID userId;
	@Column(nullable = false, length = 10) private String platform;
	@Column(nullable = false, length = 500) private String token;
	protected NotificationDevice() {}
	NotificationDevice(UUID userId, String platform, String token) { this.userId = userId; this.platform = platform; this.token = token; }
	void rebind(UUID userId, String platform) { this.userId = userId; this.platform = platform; }
	UUID getUserId() { return userId; }
	String getPlatform() { return platform; }
	String getToken() { return token; }
}
