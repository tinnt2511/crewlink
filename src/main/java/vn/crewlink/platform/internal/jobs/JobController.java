package vn.crewlink.platform.internal.jobs;

import static vn.crewlink.platform.PlatformPermissions.JOB_READ;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/platform/jobs")
@Tag(name = "Scheduled Jobs", description = "Danh mục job định kỳ, lịch chạy và lịch sử chạy")
class JobController {

	private static final int MAX_PAGE_SIZE = 200;
	private static final Set<String> STATUSES = Set.of("RUNNING", "SUCCESS", "FAILED", "INTERRUPTED");

	private final JobRegistry registry;
	private final JobRunRecorder recorder;
	private final ScheduledJobRunRepository runs;

	JobController(JobRegistry registry, JobRunRecorder recorder, ScheduledJobRunRepository runs) {
		this.registry = registry;
		this.recorder = recorder;
		this.runs = runs;
	}

	record RunView(UUID id, String jobKey, String status, Instant startedAt, Instant finishedAt, Long durationMs, String error, String node) {}

	record JobView(String key, String className, String method, String type, String schedule, Long intervalMs, Instant nextRunAt,
			boolean recordsEveryRun, boolean running, RunView lastRun, long runsSinceStart, long failuresSinceStart, long runs24h, long failures24h) {}

	record JobList(int registered, int runningNow, int failedLastRun, List<JobView> jobs) {}

	record RunPage(List<RunView> items, long total, int page, int size) {}

	@GetMapping
	@PreAuthorize("hasAuthority('" + JOB_READ + "')")
	@Operation(summary = "Các job @Scheduled đã đăng ký: lịch chạy, lần chạy tới, lần chạy gần nhất và thống kê 24 giờ")
	JobList jobs() {
		Map<String, ScheduledJobRun> latest = runs.latestPerJob().stream().collect(Collectors.toMap(ScheduledJobRun::getJobKey, r -> r));
		Map<String, ScheduledJobRunRepository.Counts> counts = runs.countsSince(Instant.now().minus(Duration.ofHours(24))).stream()
				.collect(Collectors.toMap(ScheduledJobRunRepository.Counts::getJobKey, c -> c));
		List<JobView> views = registry.jobs().stream().map(job -> {
			var memory = recorder.stats(job.key());
			RunView last = lastRun(job.key(), memory, latest.get(job.key()));
			var count = counts.get(job.key());
			boolean everyRun = job.intervalMs() == null || job.intervalMs() >= JobRegistry.PERSIST_MIN_INTERVAL_MS;
			// Job chạy dày không có dòng DB cho lần thành công, nên "24 giờ" chỉ chính xác với job ghi mọi lần.
			return new JobView(job.key(), job.className(), job.method(), job.type(), job.schedule(), job.intervalMs(), job.nextRunAt(),
					everyRun, memory != null && memory.running(), last, memory == null ? 0 : memory.runs(), memory == null ? 0 : memory.failures(),
					everyRun && count != null ? count.getRuns() : 0, count == null ? 0 : count.getFailures());
		}).toList();
		return new JobList(views.size(), (int) views.stream().filter(JobView::running).count(),
				(int) views.stream().filter(v -> v.lastRun() != null && v.lastRun().status().equals("FAILED")).count(), views);
	}

	@GetMapping("/runs")
	@PreAuthorize("hasAuthority('" + JOB_READ + "')")
	@Operation(summary = "Lịch sử chạy job, lọc theo job, trạng thái, khoảng thời gian; mới nhất trước")
	RunPage history(@RequestParam(required = false) String jobKey, @RequestParam(required = false) String status,
			@RequestParam(required = false) Instant from, @RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) throw new IllegalArgumentException("page/size không hợp lệ (size tối đa " + MAX_PAGE_SIZE + ")");
		String normalizedStatus = status == null || status.isBlank() ? null : status.trim().toUpperCase();
		if (normalizedStatus != null && !STATUSES.contains(normalizedStatus)) throw new IllegalArgumentException("Trạng thái không hợp lệ");
		Instant fromTime = from == null ? Instant.EPOCH : from;
		Instant toTime = to == null ? Instant.now().plus(Duration.ofDays(1)) : to;
		if (!fromTime.isBefore(toTime)) throw new IllegalArgumentException("from phải trước to");
		var result = runs.search(jobKey == null || jobKey.isBlank() ? null : jobKey.trim(), normalizedStatus, fromTime, toTime, PageRequest.of(page, size));
		return new RunPage(result.getContent().stream().map(JobController::view).toList(), result.getTotalElements(), result.getNumber(), result.getSize());
	}

	/** Lần chạy gần nhất: bản trong bộ nhớ nếu mới hơn (kể cả job chạy dày không có dòng DB), nếu không thì dòng DB. */
	private static RunView lastRun(String key, JobRunRecorder.Stats memory, ScheduledJobRun stored) {
		if (memory != null && memory.lastStartedAt() != null && (stored == null || !memory.lastStartedAt().isBefore(stored.getStartedAt())))
			return new RunView(null, key, memory.lastStatus(), memory.lastStartedAt(), memory.lastFinishedAt(), memory.lastDurationMs(), memory.lastError(), null);
		return stored == null ? null : view(stored);
	}

	private static RunView view(ScheduledJobRun r) {
		return new RunView(r.getId(), r.getJobKey(), r.getStatus(), r.getStartedAt(), r.getFinishedAt(), r.getDurationMs(), r.getErrorMessage(), r.getNode());
	}
}
