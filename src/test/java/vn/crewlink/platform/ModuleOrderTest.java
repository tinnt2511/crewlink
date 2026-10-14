package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class ModuleOrderTest {

	private final List<String> order = ModuleOrder.load();

	@Test
	void everyModuleWithMigrationOrSeederIsDeclared() throws Exception {
		var resolver = new PathMatchingResourcePatternResolver();
		Set<String> modules = new HashSet<>();
		for (String pattern : List.of("classpath*:vn/crewlink/**/db/migration/*.sql",
				"classpath*:vn/crewlink/**/db/seeder/*.sql")) {
			for (Resource r : resolver.getResources(pattern)) {
				modules.add(ModuleOrder.moduleOf(r.getURI().toString()));
			}
		}
		assertThat(order).containsAll(modules);
	}

	@Test
	void noDuplicates() {
		assertThat(order).doesNotHaveDuplicates();
	}

	@Test
	void dependenciesComeBeforeDependents() {
		var rules = ModuleDependencyValidator.defaultDependencies();
		rules.forEach((module, deps) -> deps.forEach(dep -> assertThat(order.indexOf(dep))
				.as("%s phải đứng trước %s", dep, module)
				.isLessThan(order.indexOf(module))));
	}
}
