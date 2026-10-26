package vn.crewlink.platform.internal.jobs;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Xóa lịch sử job quá hạn lưu giữ (mặc định 90 ngày). */
@Component
class JobRunRetentionJob {

	private static final Logger log = LoggerFactory.getLogger(JobRunRetentionJob.class);

	private final ScheduledJobRunRepository runs;
	private final Duration retention;

	JobRunRetentionJob(ScheduledJobRunRepository runs, @Value("${crewlink.jobs.retention:P90D}") Duration retention) {
		this.runs = runs;
		this.retention = retention;
	}

	@Scheduled(cron = "${crewlink.jobs.cleanup-cron:0 40 2 * * *}", zone = "Asia/Ho_Chi_Minh")
	public int purgeExpired() {
		int deleted = runs.deleteOlderThan(Instant.now().minus(retention));
		if (deleted > 0) log.info("Đã xoá {} lần chạy job cũ hơn {}", deleted, retention);
		return deleted;
	}
}
