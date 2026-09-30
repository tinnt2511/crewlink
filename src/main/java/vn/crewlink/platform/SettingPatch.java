package vn.crewlink.platform;

import java.util.List;

/** Khai báo lặp lại an toàn; không phải script SQL chạy một lần. */
public interface SettingPatch extends UpgradePatch {
	String module();
	List<SettingKey<?>> settings();
}
