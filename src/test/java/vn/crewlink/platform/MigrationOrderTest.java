package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Flyway sắp migration theo version toàn cục giữa các module, nên bảng được tham chiếu
 * (REFERENCES) phải được tạo bởi migration có version nhỏ hơn hoặc bằng migration tham chiếu.
 */
class MigrationOrderTest {

	private static final Pattern VERSION = Pattern.compile("/V(\\d+)__");
	private static final Pattern CREATE = Pattern.compile(
			"(?i)CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([\\w.\"]+)");
	private static final Pattern REFERENCES = Pattern.compile("(?i)REFERENCES\\s+([\\w.\"]+)");

	private record Migration(String name, String module, int version, String sql) {
	}

	@Test
	void referencedTablesAreCreatedByEarlierMigrations() throws Exception {
		List<Migration> migrations = load();
		Map<String, Migration> creators = new HashMap<>();
		for (Migration m : migrations) {
			Matcher c = CREATE.matcher(stripComments(m.sql()));
			while (c.find()) {
				creators.putIfAbsent(normalize(c.group(1)), m);
			}
		}

		List<String> violations = new ArrayList<>();
		for (Migration m : migrations) {
			Matcher r = REFERENCES.matcher(stripComments(m.sql()));
			while (r.find()) {
				Migration creator = creators.get(normalize(r.group(1)));
				if (creator != null && creator.version() > m.version()) {
					violations.add("%s tham chiếu %s nhưng bảng được tạo ở %s (version lớn hơn)"
							.formatted(m.name(), r.group(1), creator.name()));
				}
			}
		}
		assertThat(violations).isEmpty();
	}

	@Test
	void versionsAreUniqueAcrossModules() throws Exception {
		Map<Integer, String> seen = new HashMap<>();
		List<String> duplicates = new ArrayList<>();
		for (Migration m : load()) {
			String previous = seen.putIfAbsent(m.version(), m.name());
			if (previous != null) {
				duplicates.add("V%d: %s và %s".formatted(m.version(), previous, m.name()));
			}
		}
		assertThat(duplicates).isEmpty();
	}

	private static List<Migration> load() throws Exception {
		List<Migration> result = new ArrayList<>();
		for (Resource r : new PathMatchingResourcePatternResolver()
				.getResources("classpath*:vn/crewlink/**/db/migration/*.sql")) {
			String uri = r.getURI().toString();
			Matcher v = VERSION.matcher(uri);
			if (!v.find()) {
				continue;
			}
			result.add(new Migration(r.getFilename(), ModuleOrder.moduleOf(uri), Integer.parseInt(v.group(1)),
					new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));
		}
		return result;
	}

	private static String stripComments(String sql) {
		return sql.replaceAll("(?m)--.*$", "");
	}

	private static String normalize(String table) {
		String t = table.replace("\"", "").toLowerCase();
		return t.contains(".") ? t.substring(t.indexOf('.') + 1) : t;
	}
}
