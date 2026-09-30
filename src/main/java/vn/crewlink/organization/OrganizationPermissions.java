package vn.crewlink.organization;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;

@Component
public class OrganizationPermissions implements PermissionPatch {
	public static final String ORG_UNIT_READ = "ORG_UNIT_READ";
	public static final String ORG_UNIT_WRITE = "ORG_UNIT_WRITE";
	public static final String WORKSITE_READ = "WORKSITE_READ";
	public static final String WORKSITE_WRITE = "WORKSITE_WRITE";

	@Override
	public String module() { return "organization"; }

	@Override
	public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(ORG_UNIT_READ, "Xem cơ cấu tổ chức", Set.of("ADMIN", "HR", "MANAGER", "EMPLOYEE")),
				new PermissionDefinition(ORG_UNIT_WRITE, "Quản lý cơ cấu tổ chức", Set.of("ADMIN", "HR")),
				new PermissionDefinition(WORKSITE_READ, "Xem địa điểm / công trình", Set.of("ADMIN", "HR", "MANAGER", "EMPLOYEE")),
				new PermissionDefinition(WORKSITE_WRITE, "Quản lý địa điểm / công trình", Set.of("ADMIN", "HR"))
		);
	}
}
