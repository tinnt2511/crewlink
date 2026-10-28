package vn.crewlink.attendance;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class AttendancePermissions implements PermissionPatch {
	public static final String ATTENDANCE_READ = "ATTENDANCE_READ";
	public static final String ATTENDANCE_CONFIGURE = "ATTENDANCE_CONFIGURE";
	public static final String ATTENDANCE_PUNCH = "ATTENDANCE_PUNCH";
	public static final String ATTENDANCE_CLOSE = "ATTENDANCE_CLOSE";
	public static final String ATTENDANCE_CONFIRM = "ATTENDANCE_CONFIRM";
	public static final String ATTENDANCE_ADJUST = "ATTENDANCE_ADJUST";
	public static final String ATTENDANCE_AUDIT = "ATTENDANCE_AUDIT";
	public static final String ATTENDANCE_EXPLAIN_ON_BEHALF = "ATTENDANCE_EXPLAIN_ON_BEHALF";
	@Override public String module() { return "attendance"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(ATTENDANCE_READ, "Xem chấm công", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(ATTENDANCE_CONFIGURE, "Cấu hình ca và lịch phân ca", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(ATTENDANCE_PUNCH, "Chấm công và giải trình", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(ATTENDANCE_CLOSE, "Chốt bảng công", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(ATTENDANCE_ADJUST, "Nhập, sửa và hủy log chấm công thủ công (có lý do, có audit)", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(ATTENDANCE_AUDIT, "Xem tín hiệu chấm công bất thường (tọa độ trùng, nhảy công trình) và xử lý nghi vấn chấm hộ", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(ATTENDANCE_EXPLAIN_ON_BEHALF, "Tạo giải trình chấm công thay nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(ATTENDANCE_CONFIRM, "Xác nhận bảng công đơn vị (tổ trưởng/quản lý); quyền thực tế theo trưởng đơn vị", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)));
	}
}
