package vn.crewlink.platform.internal.jobs;

import java.net.InetAddress;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.support.ScheduledTaskObservationContext;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;

/**
 * Ghi lại mọi lần chạy của job @Scheduled qua Observation của Spring Scheduling (không cần AOP, không sửa từng job).
 * <p>
 * Job chạy dày (khoảng cách &lt; {@link JobRegistry#PERSIST_MIN_INTERVAL_MS}) không ghi mỗi lần thành công vào DB: lần lỗi vẫn được ghi,
 * lần thành công chỉ cập nhật bộ đếm trong bộ nhớ. Ghi lịch sử lỗi không bao giờ được làm hỏng job: mọi lỗi DB ở đây chỉ được log.
 */
@Component
class JobRunRecorder implements ObservationHandler<ScheduledTaskObservationContext> {

	private static final Logger log = LoggerFactory.getLogger(JobRunRecorder.class);

	/** Thống kê từ lúc khởi động của một job; bất biến, thay thế nguyên khối mỗi lần cập nhật. */
	record Stats(long runs, long failures, boolean running, Instant lastStartedAt, Instant lastFinishedAt, String lastStatus, String lastError, Long lastDurationMs) {}

	private record Active(Instant startedAt, UUID rowId) {}

	private final ScheduledJobRunRepository runs;
	private final JobRegistry registry;
	private final String node = hostName();
	private final Map<String, Stats> stats = new ConcurrentHashMap<>();

	JobRunRecorder(ScheduledJobRunRepository runs, JobRegistry registry) {
		this.runs = runs;
		this.registry = registry;
	}

	@Override
	public boolean supportsContext(Observation.Context context) {
		return context instanceof ScheduledTaskObservationContext;
	}

	@Override
	public void onStart(ScheduledTaskObservationContext context) {
		String key = key(context);
		Instant now = Instant.now();
		UUID rowId = null;
		if (registry.persistEveryRun(key)) {
			rowId = safe(() -> runs.save(new ScheduledJobRun(key, ScheduledJobRun.RUNNING, now, node)).getId());
		}
		context.put(Active.class, new Active(now, rowId));
		stats.merge(key, new Stats(0, 0, true, now, null, ScheduledJobRun.RUNNING, null, null),
				(old, fresh) -> new Stats(old.runs(), old.failures(), true, now, old.lastFinishedAt(), ScheduledJobRun.RUNNING, old.lastError(), old.lastDurationMs()));
	}

	@Override
	public void onStop(ScheduledTaskObservationContext context) {
		Active active = context.get(Active.class);
		if (active == null) return;
		String key = key(context);
		Throwable error = context.getError();
		boolean failed = error != null || !context.isComplete();
		Instant end = Instant.now();
		String message = error == null ? (failed ? "Job kết thúc không hoàn tất" : null) : describe(error);
		String status = failed ? ScheduledJobRun.FAILED : ScheduledJobRun.SUCCESS;
		long duration = Math.max(0, end.toEpochMilli() - active.startedAt().toEpochMilli());
		safe(() -> {
			ScheduledJobRun row = active.rowId() == null ? null : runs.findById(active.rowId()).orElse(null);
			// Job chạy dày: chỉ lần lỗi mới có dòng, tạo ngay lúc kết thúc.
			if (row == null && failed) row = new ScheduledJobRun(key, ScheduledJobRun.RUNNING, active.startedAt(), node);
			if (row != null) {
				row.finish(status, end, message);
				runs.save(row);
			}
			return null;
		});
		// Job chạy dày (mỗi vài giây) không log mỗi lần, tránh ngập log; lỗi của chúng đã được ghi vào lịch sử.
		if (failed) log.error("Job {} lỗi sau {} ms: {}", key, duration, message);
		else if (registry.persistEveryRun(key)) log.info("Job {} xong sau {} ms", key, duration);
		stats.merge(key, new Stats(1, failed ? 1 : 0, false, active.startedAt(), end, status, message, duration),
				(old, fresh) -> new Stats(old.runs() + 1, old.failures() + (failed ? 1 : 0), false, active.startedAt(), end, status, message, duration));
	}

	Stats stats(String key) { return stats.get(key); }

	/** Tiến trình trước đã chết giữa chừng thì các dòng RUNNING của máy này không bao giờ kết thúc. */
	@EventListener(ApplicationReadyEvent.class)
	void closeInterrupted() {
		safe(() -> {
			int n = runs.interruptRunning(node, Instant.now());
			if (n > 0) log.warn("Đóng {} lần chạy job dang dở của lần khởi động trước (INTERRUPTED)", n);
			return null;
		});
	}

	static String key(ScheduledTaskObservationContext context) {
		return JobRegistry.key(ClassUtils.getUserClass(context.getTargetClass()), context.getMethod().getName());
	}

	private static String describe(Throwable error) {
		String text = error.getClass().getSimpleName() + (error.getMessage() == null ? "" : ": " + error.getMessage());
		return text.length() > 1000 ? text.substring(0, 1000) : text;
	}

	private <T> T safe(java.util.function.Supplier<T> action) {
		try {
			return action.get();
		}
		catch (RuntimeException ex) {
			log.warn("Không ghi được lịch sử job: {}", ex.getMessage());
			return null;
		}
	}

	private static String hostName() {
		try { return InetAddress.getLocalHost().getHostName(); }
		catch (Exception ex) { return "unknown"; }
	}
}
