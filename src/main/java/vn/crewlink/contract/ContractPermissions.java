package vn.crewlink.contract;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class ContractPermissions implements PermissionPatch {
	public static final String CONTRACT_READ = "CONTRACT_READ";
	public static final String CONTRACT_WRITE = "CONTRACT_WRITE";
	@Override public String module() { return "contract"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(CONTRACT_READ, "Xem hợp đồng lao động", Set.of(Roles.ADMIN, Roles.HR, Roles.EMPLOYEE)),
				new PermissionDefinition(CONTRACT_WRITE, "Quản lý hợp đồng lao động", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
