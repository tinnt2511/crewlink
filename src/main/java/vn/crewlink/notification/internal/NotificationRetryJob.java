package vn.crewlink.notification.internal;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Lịch 2s/30s/60s nằm trên next_attempt_at, không dùng republish của Modulith.
 */
@Component
class NotificationRetryJob {

	private final JdbcTemplate jdbc;
	private final NotificationDispatcher dispatcher;

	NotificationRetryJob(JdbcTemplate jdbc, NotificationDispatcher dispatcher) {
		this.jdbc = jdbc;
		this.dispatcher = dispatcher;
	}

	@Scheduled(fixedDelayString = "${crewlink.notification.retry-delay-ms:5000}")
	void retryDue() {
		List<UUID> ids = jdbc.query("""
				SELECT id FROM notification_message
				WHERE status IN ('PENDING', 'FAILED')
				  AND next_attempt_at IS NOT NULL
				  AND next_attempt_at <= now()
				ORDER BY next_attempt_at
				LIMIT 50
				""", (rs, n) -> rs.getObject(1, UUID.class));
		for (UUID id : ids) {
			dispatcher.dispatch(id);
		}
	}
}
