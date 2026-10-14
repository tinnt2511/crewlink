package vn.crewlink.attendance;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

@Component
public class AttendanceSettings implements SettingPatch {
	public static final SettingKey<Boolean> CONFIRMATION_REQUIRED = new SettingKey<>("attendance.confirmation.required",
			Boolean.class, false, SettingScope.TENANT, SettingType.BOOLEAN,
			"Bắt buộc tổ trưởng và quản lý xác nhận bảng công từng đơn vị trước khi HR chốt tháng");
	public static final SettingKey<Integer> DISPUTE_HOURS = new SettingKey<>("attendance.confirmation.dispute_hours",
			Integer.class, 24, SettingScope.TENANT, SettingType.INTEGER,
			"Số giờ nhân viên được xem và khiếu nại sau khi tổ trưởng xác nhận (0 = không chờ)");
	@Override public String module() { return "attendance"; }
	@Override public List<SettingKey<?>> settings() { return List.of(CONFIRMATION_REQUIRED, DISPUTE_HOURS); }
}
