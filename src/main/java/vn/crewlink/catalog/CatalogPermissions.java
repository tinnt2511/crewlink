package vn.crewlink.catalog;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class CatalogPermissions implements PermissionPatch {
	public static final String CATALOG_READ = "CATALOG_READ";
	public static final String CATALOG_WRITE = "CATALOG_WRITE";
	public static final String LEGAL_PARAMETER_READ = "LEGAL_PARAMETER_READ";
	public static final String LEGAL_PARAMETER_WRITE = "LEGAL_PARAMETER_WRITE";
	@Override public String module() { return "catalog"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(CATALOG_READ, "Xem danh mục dùng chung", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(CATALOG_WRITE, "Quản lý danh mục dùng chung", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(LEGAL_PARAMETER_READ, "Xem tham số pháp lý", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(LEGAL_PARAMETER_WRITE, "Quản lý tham số pháp lý", Set.of(Roles.ADMIN, Roles.HR))
		);
	}
}
