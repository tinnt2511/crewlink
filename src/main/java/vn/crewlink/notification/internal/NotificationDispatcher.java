package vn.crewlink.notification.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import vn.crewlink.notification.NotificationQueued;
import vn.crewlink.notification.internal.FirebaseGateway.PushDelivery;

/**
 * Claim một dòng rồi gửi. Lỗi ghi mail không ném ra ngoài để Modulith không retry theo backoff của nó.
 */
@Component
class NotificationDispatcher {

	private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

	private static final String CLAIM = """
			UPDATE notification_message
			SET status = 'SENDING', updated_at = now()
			WHERE id = ? AND status IN ('PENDING', 'FAILED')
			  AND (next_attempt_at IS NULL OR next_attempt_at <= now())
			""";

	private final JdbcTemplate jdbc;
	private final FirebaseGateway firebase;
	private final ObjectMapper json = new ObjectMapper();
	private final TransactionTemplate tx;

	NotificationDispatcher(JdbcTemplate jdbc, FirebaseGateway firebase, PlatformTransactionManager transactions) {
		this.jdbc = jdbc;
		this.firebase = firebase;
		this.tx = new TransactionTemplate(transactions);
	}

	@ApplicationModuleListener
	void on(NotificationQueued event) {
		dispatch(event.messageId());
	}

	void dispatch(UUID messageId) {
		int claimed = jdbc.update(CLAIM, messageId);
		if (claimed != 1) {
			return;
		}
		MessageRow row = load(messageId);
		Map<String, Object> results = new LinkedHashMap<>();
		if (row.channels().contains("MAIL")) {
			String email = emailOf(row.recipientUserId());
			if (email == null || email.isBlank()) {
				results.put("MAIL", Map.of("status", "SKIPPED_NO_EMAIL"));
			} else {
				try {
					firebase.createMail(row.id(), email, row.title(), row.body(), pathOf(row.data()));
					results.put("MAIL", Map.of("status", "SENT", "ref", "mail/" + row.id()));
				} catch (RuntimeException ex) {
					if (isFirebaseDisabled(ex)) {
						results.put("MAIL", Map.of("status", "SKIPPED_DISABLED"));
					} else {
						Throwable root = ex;
						while (root.getCause() != null && root.getCause() != root) {
							root = root.getCause();
						}
						log.warn("MAIL lỗi message {}: {} | root={}", row.id(), ex.toString(), root.toString());
						failMail(row);
						return;
					}
				}
			}
		}
		if (row.channels().contains("PUSH")) {
			try {
				PushDelivery delivery = firebase.sendPush(row.recipientUserId(), row.title(), row.body(), pathOf(row.data()));
				results.put("PUSH", delivery == null
						? Map.of("status", "FAILED", "error", "gateway trả rỗng")
						: channelMap(delivery.status(), delivery.ref(), delivery.error()));
			} catch (RuntimeException ex) {
				results.put("PUSH", Map.of("status", "FAILED", "error", ex.getMessage() == null ? "FCM lỗi" : ex.getMessage()));
			}
		}
		if (row.channels().contains("IN_APP")) {
			results.put("IN_APP", Map.of("status", "DONE"));
		}
		UUID historyId = UUID.randomUUID();
		tx.executeWithoutResult(status -> {
			jdbc.update("""
					INSERT INTO notification_history (
					    id, tenant_id, message_id, recipient_user_id, template_code, title, body,
					    data, channels_result, idempotency_key, status, processed_at, created_at, updated_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, 'SUCCESS', now(), now(), now())
					""",
					historyId, row.tenantId(), row.id(), row.recipientUserId(), row.templateCode(), row.title(), row.body(),
					toJson(row.data()), toJson(results), row.idempotencyKey());
			jdbc.update("DELETE FROM notification_message WHERE id = ?", row.id());
		});
		if (row.channels().contains("IN_APP")) {
			try {
				firebase.sendInAppSignal(row.recipientUserId(), historyId, pathOf(row.data()));
			} catch (RuntimeException ex) {
				// Tín hiệu chỉ đánh thức tab đang mở. History vẫn là chuông.
				log.warn("Tín hiệu IN_APP không gửi được cho {}: {}", row.recipientUserId(), ex.toString());
			}
		}
	}

	/** Soft-skip MAIL khi DisabledFirebaseGateway; không chặn PUSH/IN_APP. */
	private static boolean isFirebaseDisabled(RuntimeException ex) {
		String msg = ex.getMessage();
		return msg != null && msg.contains("Firebase đang tắt");
	}

	private void failMail(MessageRow row) {
		int attempts = row.attemptCount() + 1;
		if (attempts >= 4) {
			jdbc.update("""
					UPDATE notification_message
					SET status = 'DEAD', attempt_count = ?, next_attempt_at = NULL, updated_at = now()
					WHERE id = ? AND status = 'SENDING'
					""", attempts, row.id());
			return;
		}
		Duration wait = switch (attempts) {
			case 1 -> Duration.ofSeconds(2);
			case 2 -> Duration.ofSeconds(30);
			default -> Duration.ofSeconds(60);
		};
		jdbc.update("""
				UPDATE notification_message
				SET status = 'FAILED', attempt_count = ?, next_attempt_at = ?, updated_at = now()
				WHERE id = ? AND status = 'SENDING'
				""", attempts, Timestamp.from(Instant.now().plus(wait)), row.id());
	}

	private MessageRow load(UUID id) {
		return jdbc.queryForObject("""
				SELECT id, tenant_id, recipient_user_id, template_code, title, body,
				       data::text, channels::text, idempotency_key, attempt_count
				FROM notification_message WHERE id = ?
				""", (rs, n) -> new MessageRow(
				rs.getObject("id", UUID.class),
				rs.getObject("tenant_id", UUID.class),
				rs.getObject("recipient_user_id", UUID.class),
				rs.getString("template_code"),
				rs.getString("title"),
				rs.getString("body"),
				readMap(rs.getString("data")),
				readList(rs.getString("channels")),
				rs.getString("idempotency_key"),
				rs.getInt("attempt_count")), id);
	}

	private String emailOf(UUID userId) {
		List<String> emails = jdbc.query("""
				SELECT e.email
				FROM users u
				JOIN employees e ON e.id = u.employee_id
				WHERE u.id = ?
				""", (rs, n) -> rs.getString(1), userId);
		return emails.isEmpty() ? null : emails.get(0);
	}

	private String pathOf(Map<String, String> data) {
		return data == null ? null : data.get("path");
	}

	private Map<String, Object> channelMap(String status, String ref, String error) {
		Map<String, Object> map = new LinkedHashMap<>();
		map.put("status", status);
		if (ref != null) {
			map.put("ref", ref);
		}
		if (error != null) {
			map.put("error", error);
		}
		return map;
	}

	private String toJson(Object value) {
		try {
			return json.writeValueAsString(value == null ? Map.of() : value);
		} catch (Exception ex) {
			throw new IllegalStateException("Không ghi được JSON kênh", ex);
		}
	}

	private Map<String, String> readMap(String raw) {
		if (raw == null || raw.isBlank()) {
			return Map.of();
		}
		try {
			return json.readValue(raw, new TypeReference<Map<String, String>>() {
			});
		} catch (Exception ex) {
			throw new IllegalStateException("Không đọc được data", ex);
		}
	}

	private List<String> readList(String raw) {
		try {
			return json.readValue(raw, new TypeReference<List<String>>() {
			});
		} catch (Exception ex) {
			throw new IllegalStateException("Không đọc được channels", ex);
		}
	}

	private record MessageRow(UUID id, UUID tenantId, UUID recipientUserId, String templateCode, String title,
			String body, Map<String, String> data, List<String> channels, String idempotencyKey, int attemptCount) {
	}
}
