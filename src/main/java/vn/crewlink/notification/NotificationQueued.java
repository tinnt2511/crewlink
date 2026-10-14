package vn.crewlink.notification;

import java.time.Instant;
import java.util.UUID;

/**
 * Báo dispatcher có message cần gửi sau khi transaction producer đã commit.
 * Module khác không nghe event này trong vòng build.
 */
public record NotificationQueued(UUID messageId, UUID tenantId, Instant occurredAt) {

	public NotificationQueued {
		if (occurredAt == null) {
			occurredAt = Instant.now();
		}
	}
}
