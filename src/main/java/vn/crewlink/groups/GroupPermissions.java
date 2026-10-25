package vn.crewlink.groups;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

/**
 * Quyền hệ thống của module nhóm. Quyền "trong một nhóm cụ thể" (chủ nhóm, quản trị nhóm)
 * không khai báo ở đây vì nó thuộc dữ liệu {@code group_members}, không thuộc RBAC của IAM.
 */
@Component
public class GroupPermissions implements PermissionPatch {
	public static final String GROUP_READ = "GROUP_READ";
	public static final String GROUP_CREATE = "GROUP_CREATE";
	public static final String GROUP_JOIN = "GROUP_JOIN";

	@Override public String module() { return "groups"; }

	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(GROUP_READ, "Xem nhóm và thành viên nhóm",
						Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(GROUP_CREATE, "Tạo nhóm mới",
						Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(GROUP_JOIN, "Tham gia nhóm và quản lý nhóm mình phụ trách",
						Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)));
	}
}
