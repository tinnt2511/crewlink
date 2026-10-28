package vn.crewlink.leave;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class LeavePermissions implements PermissionPatch {
	public static final String LEAVE_READ = "LEAVE_READ";
	public static final String LEAVE_REQUEST = "LEAVE_REQUEST";
	public static final String LEAVE_REQUEST_ON_BEHALF = "LEAVE_REQUEST_ON_BEHALF";
	@Override public String module() { return "leave"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(LEAVE_READ, "Xem quỹ phép và đơn từ", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(LEAVE_REQUEST, "Gửi đơn phép và đơn từ", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(LEAVE_REQUEST_ON_BEHALF, "Tạo đơn phép và đơn từ thay nhân viên", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
