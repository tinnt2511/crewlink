package vn.crewlink.platform;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** Context riêng chỉ dùng PostgreSQL, không mở HTTP hay khởi động projector/outbox. */
public class UpgradeApplication {
	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(UpgradeConfiguration.class);
		app.setWebApplicationType(WebApplicationType.NONE);
		app.setAdditionalProfiles("crew-upgrade");
		try (var context = app.run(args)) {
			var result = context.getBean(UpgradeService.class).upgrade();
			System.out.println("Crew upgrade completed: " + result.counts());
		}
	}

	@Configuration(proxyBeanMethods = false)
	@Profile("crew-upgrade")
	@EnableTransactionManagement
	@ComponentScan(basePackages = "vn.crewlink", useDefaultFilters = false,
			includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
					classes = {UpgradePatch.class, UpgradeTask.class}))
	@Import({DynamicFlywayMigrationConfig.class, SettingRegistry.class, UpgradeService.class})
	public static class UpgradeConfiguration {
		@Bean
		DataSource dataSource(Environment env) {
			return new DriverManagerDataSource(env.getRequiredProperty("spring.datasource.url"),
					env.getRequiredProperty("spring.datasource.username"), env.getRequiredProperty("spring.datasource.password"));
		}

		@Bean(initMethod = "migrate")
		Flyway flyway(DataSource dataSource, FlywayConfigurationCustomizer customizer) {
			var config = Flyway.configure().dataSource(dataSource);
			customizer.customize(config);
			return config.load();
		}

		@Bean
		JdbcTemplate jdbcTemplate(DataSource dataSource, Flyway flyway) {
			return new JdbcTemplate(dataSource);
		}

		@Bean
		PlatformTransactionManager transactionManager(DataSource dataSource) {
			return new DataSourceTransactionManager(dataSource);
		}
	}
}
