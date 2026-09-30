package vn.crewlink.platform;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SettingUpgradeService implements vn.crewlink.platform.UpgradeTask {
	@Override
	public String name() { return "settings"; }
	private final JdbcTemplate jdbc;
	private final SettingRegistry registry;

	public SettingUpgradeService(JdbcTemplate jdbc, SettingRegistry registry) {
		this.jdbc = jdbc;
		this.registry = registry;
	}

	@Transactional
	public int upgrade() {
		for (SettingRegistry.Entry entry : registry.entries()) {
			SettingKey<?> key = entry.key();
			int count = jdbc.update("""
					INSERT INTO setting_definitions (code, module_name, value_type, scope, default_value, description)
					VALUES (?, ?, ?, ?, ?, ?)
					ON CONFLICT (code) DO UPDATE SET default_value = EXCLUDED.default_value,
					description = EXCLUDED.description, updated_at = now()
					WHERE setting_definitions.module_name = EXCLUDED.module_name
					AND setting_definitions.value_type = EXCLUDED.value_type AND setting_definitions.scope = EXCLUDED.scope
					""", key.code(), entry.module(), key.settingType().name(), key.scope().name(),
					key.defaultValue().toString(), key.description());
			if (count != 1) throw new IllegalArgumentException("Incompatible setting module/type/scope: " + key.code());
		}
		return registry.entries().size();
	}
}
