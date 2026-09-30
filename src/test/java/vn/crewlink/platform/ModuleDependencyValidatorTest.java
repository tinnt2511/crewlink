package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;


class ModuleDependencyValidatorTest {

	@Test
	void passesWhenAllRequiredDependenciesArePresent() {
		Set<String> activeModules = Set.of("platform", "organization", "employee", "iam", "graph");
		Map<String, Set<String>> rules = Map.of(
				"employee", Set.of("organization"),
				"graph", Set.of("organization", "employee"));

		assertThatCode(() -> ModuleDependencyValidator.validateDependencies(activeModules, rules))
				.doesNotThrowAnyException();
	}

	@Test
	void throwsExceptionWhenRequiredModuleIsMissing() {
		// Giả lập hệ thống có employee nhưng KHÔNG có organization
		Set<String> activeModules = Set.of("platform", "employee", "iam");
		Map<String, Set<String>> rules = Map.of(
				"employee", Set.of("organization"));

		assertThatThrownBy(() -> ModuleDependencyValidator.validateDependencies(activeModules, rules))
				.isInstanceOf(ModuleDependencyException.class)
				.hasMessageContaining("Module [employee] yêu cầu bắt buộc phải có Module [organization]")
				.satisfies(ex -> {
					ModuleDependencyException mde = (ModuleDependencyException) ex;
					assertThat(mde.getSourceModule()).isEqualTo("employee");
					assertThat(mde.getMissingModule()).isEqualTo("organization");
				});
	}

	@Test
	void throwsExceptionWhenGraphModuleLacksEmployee() {
		// Giả lập hệ thống có graph và organization nhưng KHÔNG có employee
		Set<String> activeModules = Set.of("platform", "organization", "graph");
		Map<String, Set<String>> rules = Map.of(
				"graph", Set.of("organization", "employee"));

		assertThatThrownBy(() -> ModuleDependencyValidator.validateDependencies(activeModules, rules))
				.isInstanceOf(ModuleDependencyException.class)
				.hasMessageContaining("Module [graph] yêu cầu bắt buộc phải có Module [employee]");
	}

	@Test
	void discoversAllExistingCoreModules() {
		ModuleDependencyValidator validator = new ModuleDependencyValidator();
		Set<String> discovered = validator.discoverActiveModules();

		assertThat(discovered).contains("platform", "organization", "employee", "iam", "graph", "storage")
				.doesNotContain("shared", "setting", "upgrade");
	}
}
