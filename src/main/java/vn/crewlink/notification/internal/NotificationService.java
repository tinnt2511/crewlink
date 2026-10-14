package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.iam.UserDirectory;

/**
 * Tạo thông báo (idempotent theo `dedupe_key`), tạo bản giao cho các kênh khả dụng mà người nhận cho phép và
 * có thông tin liên hệ, rồi gửi nền với thử lại có giới hạn. Hộp thư trong ứng dụng luôn được ghi trước.
 */
@Service
class NotificationService {
	private static final int BATCH = 50;
	private final NotificationRepository notifications;
	private final NotificationDeliveryRepository deliveries;
	private final NotificationPreferenceRepository preferences;
	private final NotificationDeviceRepository devices;
	private final List<NotificationChannel> channels;
	private final UserDirectory users;
	private final JdbcTemplate jdbc;
	NotificationService(NotificationRepository notifications, NotificationDeliveryRepository deliveries,
			NotificationPreferenceRepository preferences, NotificationDeviceRepository devices,
			List<NotificationChannel> channels, UserDirectory users, JdbcTemplate jdbc) {
		this.notifications = notifications; this.deliveries = deliveries; this.preferences = preferences;
		this.devices = devices; this.channels = channels; this.users = users; this.jdbc = jdbc;
	}

	@Transactional
	void send(UUID tenantId, Collection<UUID> userIds, String type, String title, String body, String link, String dedupeKey) {
		for (UUID userId : new LinkedHashSet<>(userIds)) {
			if (notifications.existsByUserIdAndDedupeKey(userId, dedupeKey)) continue;
			Notification saved = notifications.save(new Notification(tenantId, userId, type, truncate(title, 200), truncate(body, 1000), link, dedupeKey));
			var contact = users.contact(userId).orElse(null);
			var prefs = preferences.findByUserId(userId).orElse(null);
			var outbound = new NotificationChannel.Outbound(saved.getId(), userId, saved.getTitle(), saved.getBody(), link,
					contact == null ? null : contact.email(), contact == null ? null : contact.phone());
			for (NotificationChannel channel : channels)
				if (channel.available() && (prefs == null || prefs.allows(channel.code())) && channel.canReach(outbound))
					deliveries.save(new NotificationDelivery(saved.getId(), channel.code()));
		}
	}

	/** Gửi các bản giao đến hạn; khóa hàng SKIP LOCKED để nhiều instance không gửi trùng. */
	@Scheduled(fixedDelayString = "${crewlink.notification.dispatch-interval-ms:30000}")
	@Transactional
	public int dispatchDue() {
		List<UUID> due = jdbc.queryForList("SELECT id FROM notification_deliveries WHERE status = 'PENDING' AND next_attempt_at <= ? "
				+ "ORDER BY next_attempt_at LIMIT " + BATCH + " FOR UPDATE SKIP LOCKED", UUID.class, java.sql.Timestamp.from(Instant.now()));
		for (UUID id : due) {
			NotificationDelivery delivery = deliveries.findById(id).orElseThrow();
			Notification n = notifications.findById(delivery.getNotificationId()).orElseThrow();
			NotificationChannel channel = channels.stream().filter(c -> c.code().equals(delivery.getChannel())).findFirst().orElse(null);
			var contact = users.contact(n.getUserId()).orElse(null);
			var message = new NotificationChannel.Outbound(n.getId(), n.getUserId(), n.getTitle(), n.getBody(), n.getLink(),
					contact == null ? null : contact.email(), contact == null ? null : contact.phone());
			try {
				if (channel == null || !channel.available()) throw new IllegalStateException("Kênh " + delivery.getChannel() + " chưa cấu hình");
				channel.send(message);
				delivery.sent();
			} catch (Exception ex) {
				delivery.failed(ex.getClass().getSimpleName() + ": " + ex.getMessage());
			}
		}
		return due.size();
	}

	@Transactional(readOnly = true)
	List<NotificationView> list(UUID userId, boolean unreadOnly, int limit) {
		var page = PageRequest.of(0, Math.max(1, Math.min(limit, 100)));
		return (unreadOnly ? notifications.findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(userId, page)
				: notifications.findByUserIdOrderByCreatedAtDesc(userId, page)).stream().map(this::view).toList();
	}
	@Transactional(readOnly = true)
	long unreadCount(UUID userId) { return notifications.countByUserIdAndReadAtIsNull(userId); }
	@Transactional
	NotificationView markRead(UUID userId, UUID id) {
		Notification n = notifications.findByIdAndUserId(id, userId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy thông báo"));
		n.markRead();
		return view(n);
	}
	@Transactional
	int markAllRead(UUID userId) { return notifications.markAllRead(userId); }

	@Transactional(readOnly = true)
	PreferencesView preferences(UUID userId) {
		var p = preferences.findByUserId(userId).orElse(null);
		java.util.Map<String, Boolean> available = new java.util.LinkedHashMap<>();
		for (NotificationChannel c : channels) available.put(c.code(), c.available());
		return new PreferencesView(p == null || p.isEmail(), p == null || p.isZns(), p == null || p.isPush(), available);
	}
	@Transactional
	PreferencesView updatePreferences(UUID userId, PreferencesRequest request) {
		preferences.findByUserId(userId).orElseGet(() -> preferences.save(new NotificationPreference(userId)))
				.update(request.email(), request.zns(), request.push());
		return preferences(userId);
	}
	@Transactional
	void registerDevice(UUID userId, DeviceRequest request) {
		// Token là duy nhất: thiết bị đổi tài khoản thì chuyển sang tài khoản mới, không nhận thông báo của người cũ.
		devices.findByToken(request.token()).ifPresentOrElse(d -> d.rebind(userId, request.platform()),
				() -> devices.save(new NotificationDevice(userId, request.platform(), request.token())));
	}
	@Transactional
	void unregisterDevice(UUID userId, String token) { devices.deleteByUserIdAndToken(userId, token); }

	private NotificationView view(Notification n) {
		return new NotificationView(n.getId(), n.getTenantId(), n.getType(), n.getTitle(), n.getBody(), n.getLink(), n.getReadAt() != null, n.getCreatedAt());
	}
	private static String truncate(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }
}
