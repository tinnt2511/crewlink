package vn.crewlink.platform.internal.trace;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Xoá nhật ký request quá hạn lưu giữ. Bảng này tăng theo MỌI request nên
 * không thể giữ vô thời hạn; audit nghiệp vụ dài hạn thuộc module audit.
 */
@Component
class ApiTraceRetentionJob {

	private static final Logger log = LoggerFactory.getLogger(ApiTraceRetentionJob.class);

	private final ApiRequestLogRepository repository;
	private final Duration retention;

	ApiTraceRetentionJob(ApiRequestLogRepository repository,
			@Value("${crewlink.trace.retention:P30D}") Duration retention) {
		this.repository = repository;
		this.retention = retention;
	}

	@Scheduled(cron = "${crewlink.trace.cleanup-cron:0 30 2 * * *}", zone = "Asia/Ho_Chi_Minh")
	@Transactional
	public int purgeExpired() {
		int deleted = repository.deleteOlderThan(Instant.now().minus(retention));
		if (deleted > 0) {
			log.info("Đã xoá {} bản ghi api_request_logs cũ hơn {}", deleted, retention);
		}
		return deleted;
	}
}
