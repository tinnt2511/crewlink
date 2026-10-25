package vn.crewlink.events;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

/**
 * Quyền hệ thống của module sự kiện. Sự kiện của nhóm do chủ nhóm/quản trị nhóm quản lý (vai trò trong nhóm),
 * chỉ sự kiện toàn công ty mới cần quyền riêng.
 */
@Component
public class EventPermissions implements PermissionPatch {
	public static final String EVENT_READ = "EVENT_READ";
	public static final String EVENT_COMPANY_MANAGE = "EVENT_COMPANY_MANAGE";

	@Override public String module() { return "events"; }

	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(EVENT_READ, "Xem lịch, trả lời tham dự và quản lý sự kiện của nhóm mình phụ trách",
						Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(EVENT_COMPANY_MANAGE, "Tạo và quản lý sự kiện toàn công ty",
						Set.of(Roles.ADMIN, Roles.HR)));
	}
}
