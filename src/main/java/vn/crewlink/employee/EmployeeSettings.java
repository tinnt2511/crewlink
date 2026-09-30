package vn.crewlink.employee;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;
import vn.crewlink.platform.SettingPatch;

@Component
public class EmployeeSettings implements SettingPatch {
	public static final SettingKey<Integer> ATTENDANCE_DEFAULT_RADIUS_M = new SettingKey<>(
			"attendance.default_radius_m", Integer.class, 200, SettingScope.TENANT, SettingType.INTEGER, "Bán kính chấm công GPS mặc định (mét)");

	public static final SettingKey<Boolean> ATTENDANCE_ALLOW_OUTSIDE_RADIUS = new SettingKey<>(
			"attendance.allow_outside_radius", Boolean.class, false, SettingScope.TENANT, SettingType.BOOLEAN, "Cho phép chấm công ngoài bán kính với cảnh báo");

	@Override
	public String module() { return "employee"; }

	@Override
	public List<SettingKey<?>> settings() {
		return List.of(ATTENDANCE_DEFAULT_RADIUS_M, ATTENDANCE_ALLOW_OUTSIDE_RADIUS);
	}
}
