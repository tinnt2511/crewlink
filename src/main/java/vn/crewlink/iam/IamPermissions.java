package vn.crewlink.iam;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class IamPermissions implements PermissionPatch {
	public static final String IAM_SSO_LINK = "IAM_SSO_LINK";
	public static final String IAM_ADMIN = "IAM_ADMIN";
	@Override public String module() { return "iam"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(IAM_SSO_LINK, "Liên kết tài khoản SSO", Set.of(Roles.ADMIN)),
				new PermissionDefinition(IAM_ADMIN, "Quản trị user, role và permission", Set.of(Roles.ADMIN)));
	}
}
