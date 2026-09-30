package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class UpgradeServiceTest {
	private UpgradeTask task(String name, List<String> calls) {
		return new UpgradeTask() {
			public String name() { return name; }
			public int upgrade() { calls.add(name); return 1; }
		};
	}

	@Test
	void discoversTasksWithoutDependingOnBusinessModuleTypes() {
		var calls = new ArrayList<String>();
		var service = new UpgradeService(mock(JdbcTemplate.class), List.of(task("settings", calls), task("permissions", calls)));
		assertThat(service.upgrade().counts()).isEqualTo(Map.of("permissions", 1, "settings", 1));
		assertThat(calls).containsExactly("permissions", "settings");
	}

	@Test
	void rejectsDuplicateTasksBeforeExecution() {
		var calls = new ArrayList<String>();
		assertThatThrownBy(() -> new UpgradeService(mock(JdbcTemplate.class), List.of(task("duplicate", calls), task("duplicate", calls))))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(calls).isEmpty();
	}
}
