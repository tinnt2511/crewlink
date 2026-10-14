package vn.crewlink.storage;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class StoragePermissions implements PermissionPatch {
	public static final String STORAGE_READ = "STORAGE_READ";
	public static final String STORAGE_WRITE = "STORAGE_WRITE";

	@Override
	public String module() { return "storage"; }

	@Override
	public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(STORAGE_READ, "Xem tệp tin lưu trữ", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(STORAGE_WRITE, "Tải lên / xoá tệp tin lưu trữ", Set.of(Roles.ADMIN, Roles.HR))
		);
	}
}
