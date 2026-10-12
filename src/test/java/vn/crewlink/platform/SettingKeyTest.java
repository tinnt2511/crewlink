package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class SettingKeyTest {
	@Test
	void definitionsAreSortedImmutableAndScopedToContext() {
		var registry = new SettingRegistry(List.of(new PlatformSettings()));
		assertThat(registry.definitions()).contains(PlatformSettings.USER_THEME);
		assertThat(registry.definitions().stream().map(SettingKey::code).toList()).isSorted();
		assertThatThrownBy(() -> registry.definitions().clear()).isInstanceOf(UnsupportedOperationException.class);
		assertThat(new SettingRegistry(List.of()).definitions()).isEmpty();
	}

	@Test
	void rejectsDuplicatesAcrossPatches() {
		assertThatThrownBy(() -> new SettingRegistry(List.of(new PlatformSettings(), new PlatformSettings())))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate setting key");
	}

	@Test
	void validatesTypeScopeAndDefaults() {
		assertThatThrownBy(() -> new SettingKey<>("test.value", String.class, "true", SettingScope.USER, SettingType.BOOLEAN, "Test"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SettingKey<>("test.value", String.class, "", SettingScope.SYSTEM, SettingType.STRING, "Test"))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new SettingKey<>("test.value", String.class, "{}", SettingScope.USER, SettingType.JSON, "Test"))
				.isInstanceOf(IllegalArgumentException.class);
		var flag = new SettingKey<>("test.flag", Boolean.class, true, SettingScope.USER, SettingType.BOOLEAN, "Test");
		assertThatThrownBy(() -> flag.parse("yes")).isInstanceOf(IllegalArgumentException.class);
		assertThat(new SettingRegistry(List.of(new PlatformSettings())).definitions().stream().map(SettingKey::code))
				.doesNotContain("notification.email.enabled", "notification.push.enabled");
		var decimal = new SettingKey<>("test.decimal", BigDecimal.class, BigDecimal.ONE, SettingScope.USER, SettingType.DECIMAL, "Test");
		assertThat(decimal.parse("2.50")).isEqualByComparingTo("2.50");
		assertThat(decimal.parse(null)).isEqualByComparingTo("1");
	}
}
