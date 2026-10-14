package vn.crewlink.notification.internal;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationView(
		UUID id,
		String templateCode,
		String title,
		String body,
		Map<String, String> data,
		Instant readAt,
		Instant processedAt
) {
}
