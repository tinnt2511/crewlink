package vn.crewlink.audit;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class AuditPermissions implements PermissionPatch {
	public static final String AUDIT_READ = "AUDIT_READ";
	@Override public String module() { return "audit"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(AUDIT_READ, "Xem nhật ký thay đổi", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
