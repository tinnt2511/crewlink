package vn.crewlink.notification;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;

@Component
public class NotificationPermissions implements PermissionPatch {
	public static final String NOTIFICATION_READ = "NOTIFICATION_READ";
	@Override public String module() { return "notification"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(NOTIFICATION_READ, "Xem thông báo và cấu hình kênh nhận của chính mình", Set.of("ADMIN", "HR", "MANAGER", "EMPLOYEE")));
	}
}
