package vn.crewlink.platform.internal.jobs;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Một lần chạy của job @Scheduled; chỉ lưu metadata và thông điệp lỗi rút gọn, không lưu stack trace. */
@Entity
@Table(name = "scheduled_job_runs")
class ScheduledJobRun extends BaseEntity {

	static final String RUNNING = "RUNNING", SUCCESS = "SUCCESS", FAILED = "FAILED", INTERRUPTED = "INTERRUPTED";

	@Column(name = "job_key", nullable = false, length = 200)
	private String jobKey;

	@Column(nullable = false, length = 12)
	private String status;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	@Column(name = "duration_ms")
	private Long durationMs;

	@Column(name = "error_message", length = 1000)
	private String errorMessage;

	@Column(nullable = false, length = 100)
	private String node;

	protected ScheduledJobRun() {}

	ScheduledJobRun(String jobKey, String status, Instant startedAt, String node) {
		this.jobKey = jobKey;
		this.status = status;
		this.startedAt = startedAt;
		this.node = node;
	}

	void finish(String status, Instant finishedAt, String error) {
		this.status = status;
		this.finishedAt = finishedAt;
		this.durationMs = Math.max(0, finishedAt.toEpochMilli() - startedAt.toEpochMilli());
		this.errorMessage = error == null ? null : error.length() > 1000 ? error.substring(0, 1000) : error;
	}

	String getJobKey() { return jobKey; }
	String getStatus() { return status; }
	Instant getStartedAt() { return startedAt; }
	Instant getFinishedAt() { return finishedAt; }
	Long getDurationMs() { return durationMs; }
	String getErrorMessage() { return errorMessage; }
	String getNode() { return node; }
}
