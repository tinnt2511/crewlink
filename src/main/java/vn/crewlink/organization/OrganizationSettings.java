package vn.crewlink.organization;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;
import vn.crewlink.platform.SettingPatch;

@Component
public class OrganizationSettings implements SettingPatch {
	public static final SettingKey<String> COMPANY_TIMEZONE = new SettingKey<>(
			"company.timezone", String.class, "Asia/Ho_Chi_Minh", SettingScope.TENANT, SettingType.STRING, "Múi giờ làm việc chuẩn của công ty");

	@Override
	public String module() { return "organization"; }

	@Override
	public List<SettingKey<?>> settings() {
		return List.of(COMPANY_TIMEZONE);
	}
}
