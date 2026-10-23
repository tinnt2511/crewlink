package vn.crewlink.document;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

@Component
public class DocumentPermissions implements PermissionPatch {
	public static final String DOCUMENT_READ = "DOCUMENT_READ";
	public static final String DOCUMENT_MANAGE = "DOCUMENT_MANAGE";
	@Override public String module() { return "document"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(DOCUMENT_READ, "Xem hồ sơ công ty", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(DOCUMENT_MANAGE, "Quản lý hồ sơ công ty (kể cả tài liệu mật)", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
