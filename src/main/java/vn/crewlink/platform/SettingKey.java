package vn.crewlink.platform;

import java.math.BigDecimal;

/** Khai báo kiểu/default tại module sở hữu; SettingRegistry kiểm tra mã trùng toàn ứng dụng. */
public record SettingKey<T>(String code, Class<T> typeClass, T defaultValue,
		SettingScope scope, SettingType settingType, String description) {
	public SettingKey {
		if (code == null || !code.matches("[a-z][a-z0-9_.]{0,99}") || description == null || description.isBlank()) {
			throw new IllegalArgumentException("Invalid setting definition: " + code);
		}
		if (scope != SettingScope.USER && scope != SettingScope.TENANT) {
			throw new IllegalArgumentException("Setting scope must be USER or TENANT: " + code);
		}
		Class<?> expected = settingType == null ? null : switch (settingType) {
			case STRING -> String.class;
			case INTEGER -> Integer.class;
			case BOOLEAN -> Boolean.class;
			case DECIMAL -> BigDecimal.class;
			case JSON -> null;
		};
		if (expected == null || expected != typeClass || !typeClass.isInstance(defaultValue)) {
			throw new IllegalArgumentException("Unsupported type or invalid default for " + code);
		}
	}

	public T parse(String rawValue) {
		if (rawValue == null || rawValue.isBlank()) return defaultValue;
		Object value = switch (settingType) {
			case STRING -> rawValue;
			case INTEGER -> Integer.valueOf(rawValue);
			case BOOLEAN -> {
				if (!rawValue.equals("true") && !rawValue.equals("false")) {
					throw new IllegalArgumentException("Invalid boolean for " + code);
				}
				yield Boolean.valueOf(rawValue);
			}
			case DECIMAL -> new BigDecimal(rawValue);
			case JSON -> throw new IllegalArgumentException("JSON settings are not supported");
		};
		return typeClass.cast(value);
	}
}
