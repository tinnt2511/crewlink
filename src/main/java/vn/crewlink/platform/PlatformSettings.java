package vn.crewlink.platform;

import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class PlatformSettings implements SettingPatch {
	public static final SettingKey<String> USER_THEME = new SettingKey<>(
			"user.theme", String.class, "system", SettingScope.USER, SettingType.STRING, "Giao diện: light / dark / system");

	public static final SettingKey<String> USER_LOCALE = new SettingKey<>(
			"user.locale", String.class, "vi", SettingScope.USER, SettingType.STRING, "Ngôn ngữ hiển thị: vi / en");

	public static final SettingKey<Boolean> NOTIFICATION_EMAIL_ENABLED = new SettingKey<>(
			"notification.email.enabled", Boolean.class, true, SettingScope.USER, SettingType.BOOLEAN, "Nhận thông báo qua Email");

	public static final SettingKey<Boolean> NOTIFICATION_PUSH_ENABLED = new SettingKey<>(
			"notification.push.enabled", Boolean.class, true, SettingScope.USER, SettingType.BOOLEAN, "Nhận thông báo đẩy trên Mobile / Web");

	@Override
	public String module() { return "platform"; }

	@Override
	public List<SettingKey<?>> settings() {
		return List.of(USER_THEME, USER_LOCALE, NOTIFICATION_EMAIL_ENABLED, NOTIFICATION_PUSH_ENABLED);
	}
}
