package vn.crewlink.events.internal;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Mỗi phút gửi nhắc cho các buổi đến hạn. Chạy lại hay chạy song song nhiều instance đều an toàn vì
 * idempotencyKey của thông báo gắn với (sự kiện, buổi, người nhận).
 */
@Component
class EventReminderJob {
	private static final Logger log = LoggerFactory.getLogger(EventReminderJob.class);
	private final EventService service;

	EventReminderJob(EventService service) { this.service = service; }

	@Scheduled(fixedDelayString = "${crewlink.events.reminder-delay-ms:60000}",
			initialDelayString = "${crewlink.events.reminder-initial-delay-ms:60000}")
	void run() {
		try {
			int sent = service.sendDueReminders(Instant.now());
			if (sent > 0) log.info("Đã gửi {} nhắc lịch sự kiện", sent);
		} catch (RuntimeException ex) {
			log.warn("Gửi nhắc lịch sự kiện lỗi, sẽ thử lại ở lượt sau", ex);
		}
	}
}
