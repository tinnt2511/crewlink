package vn.crewlink.policy;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

@Component
public class PolicyPermissions implements PermissionPatch {
	public static final String POLICY_READ = "POLICY_READ";
	public static final String POLICY_CONFIGURE = "POLICY_CONFIGURE";
	@Override public String module() { return "policy"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(POLICY_READ, "Xem chính sách và chính sách áp dụng cho nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(POLICY_CONFIGURE, "Tạo chính sách và gán theo công ty/đơn vị/vị trí/cá nhân", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
