package vn.crewlink.platform;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;

import org.springframework.stereotype.Component;

/** Registry theo application context để không phụ thuộc thứ tự load class hay static state. */
@Component
public class SettingRegistry {
	public record Entry(String module, SettingKey<?> key) {}
	private final Map<String, Entry> entries;

	public SettingRegistry(List<SettingPatch> patches) {
		Map<String, Entry> definitions = new LinkedHashMap<>();
		for (SettingPatch patch : patches) {
			if (patch.module() == null || !patch.module().matches("[a-z][a-z0-9_]{0,99}")) {
				throw new IllegalArgumentException("Invalid settings module: " + patch.module());
			}
			for (SettingKey<?> key : patch.settings()) {
				if (definitions.putIfAbsent(key.code(), new Entry(patch.module(), key)) != null) {
					throw new IllegalArgumentException("Duplicate setting key: " + key.code());
				}
			}
		}
		entries = Map.copyOf(definitions);
	}

	public SettingKey<?> findByCode(String code) {
		Entry entry = entries.get(code);
		return entry == null ? null : entry.key();
	}

	public List<Entry> entries() {
		return entries.values().stream().sorted(Comparator.comparing(entry -> entry.key().code())).toList();
	}

	public List<SettingKey<?>> definitions() {
		return entries().stream().map(Entry::key).toList();
	}
}
