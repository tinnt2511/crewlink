package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.PermissionUpgradeService;
import vn.crewlink.support.AbstractIntegrationTest;

class UpgradeIntegrationTest extends AbstractIntegrationTest {
	@Autowired JdbcTemplate jdbc;
	@Autowired PlatformTransactionManager transactionManager;
	@Autowired UpgradeService upgradeService;
	@Autowired SettingRegistry registry;

	private PermissionPatch permissions(String module, PermissionDefinition... definitions) {
		return new PermissionPatch() {
			public String module() { return module; }
			public List<PermissionDefinition> permissions() { return List.of(definitions); }
		};
	}

	private SettingRegistry settings(String module, SettingKey<?>... keys) {
		return new SettingRegistry(List.of(new SettingPatch() {
			public String module() { return module; }
			public List<SettingKey<?>> settings() { return List.of(keys); }
		}));
	}

	@Test
	void standaloneUpgradeDiscoversModulesAndPreservesIdsAndOverridesOnRerun() {
		UUID permissionId = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'EMPLOYEE_READ'", UUID.class);
		UUID tenant = UUID.randomUUID();
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO tenant_settings (id, tenant_id, setting_key, setting_value, value_type) VALUES (?, ?, 'company.timezone', 'UTC', 'STRING')", UUID.randomUUID(), tenant);
		jdbc.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'user.theme', 'dark', 'STRING')", UUID.randomUUID(), user);
		String[] args = {"--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
				"--spring.datasource.username=" + POSTGRES.getUsername(),
				"--spring.datasource.password=" + POSTGRES.getPassword()};
		UpgradeApplication.main(args);
		UpgradeApplication.main(args);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM setting_definitions", Integer.class)).isEqualTo(registry.definitions().size());
		assertThat(jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'EMPLOYEE_READ'", UUID.class)).isEqualTo(permissionId);
		assertThat(jdbc.queryForObject("SELECT module_name FROM permissions WHERE code = 'EMPLOYEE_READ'", String.class)).isEqualTo("employee");
		assertThat(jdbc.queryForObject("SELECT setting_value FROM tenant_settings WHERE tenant_id = ?", String.class, tenant)).isEqualTo("UTC");
		assertThat(jdbc.queryForObject("SELECT setting_value FROM user_settings WHERE user_id = ?", String.class, user)).isEqualTo("dark");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM role_permissions WHERE permission_id = ?", Integer.class, permissionId)).isEqualTo(4);
	}

	@Test
	void insertsNewDefinitionsAndUpdatesMetadataWithoutDuplicates() {
		new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
			var patch = permissions("test", new PermissionDefinition("TEST_UPGRADE_READ", "Test read", Set.of("ADMIN")));
			var permissionService = new PermissionUpgradeService(jdbc, List.of(patch));
			var key = new SettingKey<>("test.upgrade", Integer.class, 5, SettingScope.TENANT, SettingType.INTEGER, "First");
			var service = new UpgradeService(jdbc, List.of(permissionService, new SettingUpgradeService(jdbc, settings("test", key))));
			assertThat(service.upgrade()).isEqualTo(new UpgradeService.Result(Map.of("permissions", 1, "settings", 1)));
			service.upgrade();
			assertThat(jdbc.queryForObject("SELECT count(*) FROM permissions WHERE code = 'TEST_UPGRADE_READ'", Integer.class)).isEqualTo(1);
			assertThat(jdbc.queryForObject("SELECT count(*) FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id WHERE p.code = 'TEST_UPGRADE_READ'", Integer.class)).isEqualTo(1);
			var updated = new SettingKey<>("test.upgrade", Integer.class, 10, SettingScope.TENANT, SettingType.INTEGER, "Updated");
			new SettingUpgradeService(jdbc, settings("test", updated)).upgrade();
			assertThat(jdbc.queryForObject("SELECT default_value FROM setting_definitions WHERE code = 'test.upgrade'", String.class)).isEqualTo("10");
			tx.setRollbackOnly();
		});
	}

	@Test
	void alwaysGrantsNewPermissionToAdminInAdditionToDeclaredRoles() {
		new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
			var patch = permissions("test", new PermissionDefinition("TEST_ADMIN_DEFAULT", "Test admin default", Set.of("HR")));
			new PermissionUpgradeService(jdbc, List.of(patch)).upgrade();
			assertThat(jdbc.queryForObject("""
					SELECT count(*) FROM role_permissions rp
					JOIN permissions p ON p.id = rp.permission_id
					JOIN roles r ON r.id = rp.role_id
					WHERE p.code = 'TEST_ADMIN_DEFAULT' AND r.code IN ('ADMIN', 'HR')
					""", Integer.class)).isEqualTo(2);
			tx.setRollbackOnly();
		});
	}

	@Test
	void rejectsDuplicatePermissionAndMissingRole() {
		var definition = new PermissionDefinition("TEST_UPGRADE_READ", "Test", Set.of("ADMIN"));
		assertThatThrownBy(() -> new PermissionUpgradeService(jdbc, List.of(permissions("one", definition), permissions("two", definition))).upgrade())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate permission");
		var unknown = new PermissionDefinition("TEST_UPGRADE_READ", "Test", Set.of("MISSING_ROLE"));
		assertThatThrownBy(() -> new PermissionUpgradeService(jdbc, List.of(permissions("test", unknown))).upgrade())
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Unknown role");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM permissions WHERE code = 'TEST_UPGRADE_READ'", Integer.class)).isZero();
	}

	@Test
	void rollsBackPermissionWritesIfSettingsFail() {
		upgradeService.upgrade();
		var incompatible = new SettingKey<>("user.theme", Integer.class, 1, SettingScope.USER, SettingType.INTEGER, "Invalid change");
		var permissionService = new PermissionUpgradeService(jdbc, List.of(permissions("test",
				new PermissionDefinition("TEST_UPGRADE_ROLLBACK", "Rollback", Set.of("ADMIN")))));
		var service = new UpgradeService(jdbc, List.of(permissionService, new SettingUpgradeService(jdbc, settings("platform", incompatible))));
		assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> service.upgrade()))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Incompatible setting");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM permissions WHERE code = 'TEST_UPGRADE_ROLLBACK'", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT value_type FROM setting_definitions WHERE code = 'user.theme'", String.class)).isEqualTo("STRING");
	}

	@Test
	void rejectsTakingOwnershipOfAnotherModulesPermission() {
		upgradeService.upgrade();
		var service = new PermissionUpgradeService(jdbc, List.of(permissions("wrong",
				new PermissionDefinition("EMPLOYEE_READ", "Wrong owner", Set.of()))));
		assertThatThrownBy(() -> service.upgrade()).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("another module");
		assertThat(jdbc.queryForObject("SELECT module_name FROM permissions WHERE code = 'EMPLOYEE_READ'", String.class)).isEqualTo("employee");
	}
	@Test
	void migratesLegacyCatalogOwnerWithoutChangingOverridesOrHistory() {
		String database = "platform_merge_" + UUID.randomUUID().toString().replace("-", "");
		jdbc.execute("CREATE DATABASE " + database);
		String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + database);
		var configuration = org.flywaydb.core.Flyway.configure()
				.dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
		new DynamicFlywayMigrationConfig().dynamicFlywayLocationsCustomizer().customize(configuration);
		configuration.target("11").load().migrate();
		var scoped = new JdbcTemplate(new org.springframework.jdbc.datasource.DriverManagerDataSource(
				url, POSTGRES.getUsername(), POSTGRES.getPassword()));
		scoped.update("INSERT INTO setting_definitions (code, module_name, value_type, scope, default_value, description) VALUES ('user.theme', 'setting', 'STRING', 'USER', 'system', 'Theme')");
		UUID user = UUID.randomUUID();
		scoped.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'user.theme', 'dark', 'STRING')", UUID.randomUUID(), user);
		var checksums = scoped.queryForList("SELECT version, checksum FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank");
		configuration.target(org.flywaydb.core.api.MigrationVersion.LATEST).load().migrate();
		assertThat(scoped.queryForObject("SELECT module_name FROM setting_definitions WHERE code = 'user.theme'", String.class)).isEqualTo("platform");
		assertThat(scoped.queryForObject("SELECT setting_value FROM user_settings WHERE user_id = ?", String.class, user)).isEqualTo("dark");
		assertThat(scoped.queryForList("SELECT version, checksum FROM flyway_schema_history WHERE version IS NOT NULL AND CAST(version AS integer) <= 11 ORDER BY installed_rank")).isEqualTo(checksums);
		new SettingUpgradeService(scoped, registry).upgrade();
		assertThat(scoped.queryForObject("SELECT count(*) FROM setting_definitions WHERE module_name = 'platform'", Integer.class)).isEqualTo(4);
	}

}
