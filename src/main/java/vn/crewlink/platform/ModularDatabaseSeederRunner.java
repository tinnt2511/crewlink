package vn.crewlink.platform;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

/**
 * Tự động quét và thực thi các file seeder từ tất cả các module (vn/crewlink/{module}/db/seeder/*.sql)
 * khi kích hoạt thuộc tính: crewlink.seeder.enabled=true hoặc cờ dòng lệnh --crewlink.seeder.enabled=true.
 */
@Component
@ConditionalOnProperty(name = "crewlink.seeder.enabled", havingValue = "true")
public class ModularDatabaseSeederRunner implements ApplicationRunner {

	private static final Logger log = LoggerFactory.getLogger(ModularDatabaseSeederRunner.class);

	private static final List<String> SEED_ORDER = List.of(
			"seed_setting.sql",
			"seed_organization.sql",
			"seed_employee.sql",
			"seed_iam.sql",
			"seed_storage.sql");

	private final DataSource dataSource;

	public ModularDatabaseSeederRunner(DataSource dataSource) {
		this.dataSource = dataSource;
	}

	@Override
	public void run(ApplicationArguments args) throws Exception {
		log.info("Starting Modular Database Seeder scanning across modules...");
		ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
		Resource[] seederFiles = resolver.getResources("classpath*:vn/crewlink/**/db/seeder/*.sql");

		if (seederFiles.length == 0) {
			log.info("No seeder files found in classpath*:vn/crewlink/**/db/seeder/*.sql");
			return;
		}

		// Seeder phụ thuộc nhau qua khóa ngoại (positions -> org_units...), nên chạy theo thứ tự cố định
		// (khớp `crew seed`); file không nằm trong danh sách chạy sau cùng, theo tên file.
		Arrays.sort(seederFiles, Comparator.comparingInt(ModularDatabaseSeederRunner::orderOf)
				.thenComparing(Resource::getFilename));

		try (var connection = dataSource.getConnection()) {
			for (Resource resource : seederFiles) {
				if (isBlankScript(resource)) {
					log.info("Skipping module seeder script with no statements: {}", resource.getFilename());
					continue;
				}
				log.info("Executing module seeder script: {}", resource.getFilename());
				ScriptUtils.executeSqlScript(connection, resource);
			}
			log.info("Successfully executed all {} module seeder script(s).", seederFiles.length);
		}
		catch (Exception e) {
			log.error("Failed to execute database seeders", e);
			throw e;
		}
	}

	private static int orderOf(Resource resource) {
		int index = SEED_ORDER.indexOf(resource.getFilename());
		return index >= 0 ? index : SEED_ORDER.size();
	}

	// Spring ScriptUtils ném lỗi với script không có câu lệnh nào (chỉ comment), nên bỏ qua các file đó.
	private static boolean isBlankScript(Resource resource) throws IOException {
		try (Reader reader = new InputStreamReader(resource.getInputStream(), StandardCharsets.UTF_8)) {
			return new java.io.BufferedReader(reader).lines()
					.map(String::strip)
					.noneMatch(line -> !line.isEmpty() && !line.startsWith("--"));
		}
	}
}
