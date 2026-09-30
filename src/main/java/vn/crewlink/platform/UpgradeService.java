package vn.crewlink.platform;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Comparator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UpgradeService {
	public record Result(Map<String, Integer> counts) {
		public Result { counts = Map.copyOf(counts); }
	}
	private final JdbcTemplate jdbc;
	private final List<UpgradeTask> tasks;

	public UpgradeService(JdbcTemplate jdbc, List<UpgradeTask> tasks) {
		this.jdbc = jdbc;
		this.tasks = tasks.stream().sorted(Comparator.comparing(UpgradeTask::name)).toList();
		if (this.tasks.stream().map(UpgradeTask::name).distinct().count() != this.tasks.size()) {
			throw new IllegalArgumentException("Duplicate upgrade task name");
		}
	}

	@Transactional
	public Result upgrade() {
		// Khóa dùng chung giữ các lần upgrade đồng thời không xen kẽ nhau.
		jdbc.execute("SELECT pg_advisory_xact_lock(718420260930)");
		Map<String, Integer> counts = new LinkedHashMap<>();
		for (UpgradeTask task : tasks) counts.put(task.name(), task.upgrade());
		return new Result(counts);
	}
}
