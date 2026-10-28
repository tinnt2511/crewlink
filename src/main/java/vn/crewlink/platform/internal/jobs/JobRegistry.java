package vn.crewlink.platform.internal.jobs;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.IntervalTask;
import org.springframework.scheduling.config.FixedRateTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/** Danh mục job @Scheduled đã đăng ký, lấy trực tiếp từ bộ lập lịch của Spring nên luôn khớp với code đang chạy. */
@Component
class JobRegistry {

	/** Job chạy thưa hơn mốc này thì ghi từng lần chạy vào DB; dày hơn thì chỉ ghi lần lỗi. */
	static final long PERSIST_MIN_INTERVAL_MS = 5 * 60_000L;

	record Job(String key, String className, String method, String type, String schedule, Long intervalMs, Instant nextRunAt) {}

	private final ObjectProvider<ScheduledTaskHolder> holders;

	JobRegistry(ObjectProvider<ScheduledTaskHolder> holders) { this.holders = holders; }

	static String key(Class<?> type, String method) { return type.getSimpleName() + "." + method; }

	/** Mọi job, sắp theo tên; một job đăng ký hai lần (nhiều holder) chỉ tính một. */
	List<Job> jobs() {
		Map<String, Job> byKey = new LinkedHashMap<>();
		holders.orderedStream().forEach(holder -> {
			for (ScheduledTask scheduled : holder.getScheduledTasks()) {
				Job job = describe(scheduled);
				if (job != null) byKey.putIfAbsent(job.key(), job);
			}
		});
		List<Job> out = new ArrayList<>(byKey.values());
		out.sort(Comparator.comparing(Job::key));
		return out;
	}

	/** Job lạ (chưa đăng ký) mặc định ghi mọi lần chạy; chỉ job chạy dày đã biết mới bị giảm tải. */
	boolean persistEveryRun(String key) {
		return jobs().stream().filter(j -> j.key().equals(key)).findFirst()
				.map(j -> j.intervalMs() == null || j.intervalMs() >= PERSIST_MIN_INTERVAL_MS).orElse(true);
	}

	private static Job describe(ScheduledTask scheduled) {
		Task task = scheduled.getTask();
		if (!(unwrap(task.getRunnable()) instanceof ScheduledMethodRunnable runnable)) return null;
		Class<?> type = ClassUtils.getUserClass(runnable.getTarget());
		String method = runnable.getMethod().getName();
		Instant next = scheduled.nextExecution();
		if (task instanceof CronTask cron) return new Job(key(type, method), type.getName(), method, "CRON", cron.getExpression(), null, next);
		if (task instanceof IntervalTask interval) {
			String kind = task instanceof FixedRateTask ? "FIXED_RATE" : "FIXED_DELAY";
			return new Job(key(type, method), type.getName(), method, kind, interval.getInterval() + " ms", interval.getInterval(), next);
		}
		return new Job(key(type, method), type.getName(), method, "OTHER", task.toString(), null, next);
	}

	/**
	 * Spring 6.1+ bọc runnable của mỗi {@link Task} trong một lớp ghi nhận kết quả (không công khai), nên {@code getRunnable()}
	 * không còn là {@link ScheduledMethodRunnable}. Gỡ từng lớp bọc qua trường {@code runnable}; test JobRegistryTest bắt được
	 * nếu phiên bản Spring sau này đổi cấu trúc.
	 */
	private static Runnable unwrap(Runnable runnable) {
		Runnable current = runnable;
		for (int depth = 0; depth < 5 && current != null && !(current instanceof ScheduledMethodRunnable); depth++) {
			try {
				Field field = current.getClass().getDeclaredField("runnable");
				field.setAccessible(true);
				current = field.get(current) instanceof Runnable inner ? inner : null;
			} catch (ReflectiveOperationException | RuntimeException e) {
				return null;
			}
		}
		return current;
	}
}
