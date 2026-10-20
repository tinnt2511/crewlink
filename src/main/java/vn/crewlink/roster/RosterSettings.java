package vn.crewlink.roster;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

@Component
public class RosterSettings implements SettingPatch {
	public static final SettingKey<Integer> OT_MONTHLY_CAP_HOURS = new SettingKey<>("roster.ot.monthly_cap_hours",
			Integer.class, 40, SettingScope.TENANT, SettingType.INTEGER,
			"Trần giờ làm thêm mỗi tháng của một nhân viên khi gợi ý người thay ca");
	public static final SettingKey<Integer> MIN_REST_HOURS = new SettingKey<>("roster.min_rest_hours",
			Integer.class, 12, SettingScope.TENANT, SettingType.INTEGER,
			"Số giờ nghỉ tối thiểu giữa hai ca liên tiếp khi gợi ý người thay ca");
	@Override public String module() { return "roster"; }
	@Override public List<SettingKey<?>> settings() { return List.of(OT_MONTHLY_CAP_HOURS, MIN_REST_HOURS); }
}
