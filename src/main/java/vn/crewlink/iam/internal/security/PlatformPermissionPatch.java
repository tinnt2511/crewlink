package vn.crewlink.iam.internal.security;

import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;
import vn.crewlink.platform.PlatformPermissions;

/**
 * Đăng ký permission của module platform vào catalog. Đặt ở iam vì platform
 * không được phụ thuộc iam (xem {@link PlatformPermissions}).
 */
@Component
class PlatformPermissionPatch implements PermissionPatch {

	@Override
	public String module() {
		return "platform";
	}

	@Override
	public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(PlatformPermissions.API_TRACE_READ,
				"Xem nhật ký truy vết request API", Set.of(Roles.ADMIN)),
				new PermissionDefinition(PlatformPermissions.JOB_READ,
						"Xem danh mục job định kỳ, lịch chạy và lịch sử chạy", Set.of(Roles.ADMIN)));
	}
}
