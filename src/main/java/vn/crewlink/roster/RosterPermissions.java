package vn.crewlink.roster;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

@Component
public class RosterPermissions implements PermissionPatch {
	public static final String ROSTER_READ = "ROSTER_READ";
	public static final String ROSTER_CONFIGURE = "ROSTER_CONFIGURE";
	public static final String ROSTER_SWAP = "ROSTER_SWAP";
	@Override public String module() { return "roster"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(ROSTER_READ, "Xem kỹ năng, dây chuyền và ô ca", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(ROSTER_CONFIGURE, "Quản lý kỹ năng, dây chuyền và phân ca", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(ROSTER_SWAP, "Gửi nguyện vọng đổi ca", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)));
	}
}
