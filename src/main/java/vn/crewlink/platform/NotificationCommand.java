package vn.crewlink.platform;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Một lần gửi cho đúng một {@code users.id}.
 * {@code channels} null thì lấy channel_default của template, không union với preference.
 */
public record NotificationCommand(
		UUID tenantId,
		UUID recipientUserId,
		String templateCode,
		Map<String, String> params,
		Map<String, String> data,
		Set<NotificationChannel> channels,
		String idempotencyKey,
		Instant scheduledAt
) {
}
