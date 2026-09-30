package vn.crewlink.platform;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Tự động quét và nạp tất cả các thư mục migration từ các module (vn/crewlink/{module}/db/migration).
 * Giúp cấu hình Flyway hoàn toàn động, không cần khai báo cứng từng module trong application.yml.
 */
@Configuration(proxyBeanMethods = false)
public class DynamicFlywayMigrationConfig {

	private static final Logger log = LoggerFactory.getLogger(DynamicFlywayMigrationConfig.class);

	@Bean
	public FlywayConfigurationCustomizer dynamicFlywayLocationsCustomizer() {
		return configuration -> {
			try {
				PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
				Resource[] resources = resolver.getResources("classpath*:vn/crewlink/**/db/migration/*.sql");
				Set<String> locations = new LinkedHashSet<>();

				for (Resource resource : resources) {
					String uri = resource.getURI().toString();
					int idx = uri.indexOf("vn/crewlink/");
					if (idx != -1) {
						int migrationIdx = uri.indexOf("/db/migration", idx);
						if (migrationIdx != -1) {
							String relativeFolder = uri.substring(idx, migrationIdx + "/db/migration".length());
							locations.add("classpath:" + relativeFolder);
						}
					}
				}

				if (!locations.isEmpty()) {
					log.info("Auto-discovered {} Flyway migration location(s): {}", locations.size(), locations);
					configuration.locations(locations.toArray(new String[0]));
				}
				else {
					log.warn("No modular Flyway migration folders found under vn/crewlink/**/db/migration");
				}
			}
			catch (IOException e) {
				log.error("Failed to dynamically discover Flyway migration locations", e);
			}
		};
	}
}
