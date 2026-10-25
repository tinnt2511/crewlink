package vn.crewlink.leave;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

@Component
public class LeaveSettings implements SettingPatch {
	public static final SettingKey<Integer> ANNUAL_DAYS = key("leave.annual.days", "Số ngày phép năm cơ bản; 0 khi chưa cấu hình");
	public static final SettingKey<Integer> SENIORITY_YEARS = key("leave.seniority.years_per_bonus", "Số năm thâm niên để cộng một ngày; 0 để tắt");
	public static final SettingKey<Integer> CARRYOVER_MAX_DAYS = key("leave.carryover.max_days", "Giới hạn ngày phép chuyển năm; 0 để tắt");
	public static final SettingKey<Integer> CARRYOVER_EXPIRY_MONTH = key("leave.carryover.expiry_month", "Tháng cuối sử dụng phép chuyển; 0 để không hết hạn");
	/** Khóa trong {@code value} của chính sách loại LEAVE; có thì thắng tham số tenant tương ứng ở trên. */
	public static final String POLICY_ANNUAL_DAYS = "annualDays";
	public static final String POLICY_SENIORITY_YEARS = "seniorityYearsPerBonus";
	public static final String POLICY_CARRYOVER_MAX_DAYS = "carryoverMaxDays";
	public static final String POLICY_CARRYOVER_EXPIRY_MONTH = "carryoverExpiryMonth";
	private static SettingKey<Integer> key(String code, String description) {
		return new SettingKey<>(code, Integer.class, 0, SettingScope.TENANT, SettingType.INTEGER, description);
	}
	@Override public String module() { return "leave"; }
	@Override public List<SettingKey<?>> settings() {
		return List.of(ANNUAL_DAYS, SENIORITY_YEARS, CARRYOVER_MAX_DAYS, CARRYOVER_EXPIRY_MONTH);
	}
}
