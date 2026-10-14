package vn.crewlink.integration;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class IntegrationPermissions implements PermissionPatch {
	public static final String INTEGRATION_MANAGE = "INTEGRATION_MANAGE";
	public static final String INTEGRATION_INGEST = "INTEGRATION_INGEST";
	public static final String INTEGRATION_EXPORT = "INTEGRATION_EXPORT";
	@Override public String module() { return "integration"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(INTEGRATION_MANAGE, "Quản lý webhook", Set.of(Roles.ADMIN)),
				new PermissionDefinition(INTEGRATION_INGEST, "Nhập dữ liệu hệ thống ngoài", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(INTEGRATION_EXPORT, "Xuất dữ liệu hệ thống ngoài", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
