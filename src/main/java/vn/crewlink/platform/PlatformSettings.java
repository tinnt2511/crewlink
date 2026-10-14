package vn.crewlink.platform;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PlatformSettings implements SettingPatch {
	public static final SettingKey<String> USER_THEME = new SettingKey<>(
			"user.theme", String.class, "system", SettingScope.USER, SettingType.STRING, "Giao diện: light / dark / system");

	public static final SettingKey<String> USER_LOCALE = new SettingKey<>(
			"user.locale", String.class, "vi", SettingScope.USER, SettingType.STRING, "Ngôn ngữ hiển thị: vi / en");

	@Override
	public String module() { return "platform"; }

	@Override
	public List<SettingKey<?>> settings() {
		return List.of(USER_THEME, USER_LOCALE);
	}
}
