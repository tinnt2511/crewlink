package vn.crewlink.iam;

import java.util.List;

/** Module cung cấp bean triển khai interface này; upgrade tự thu thập tất cả bean. */
public interface PermissionPatch extends vn.crewlink.platform.UpgradePatch {
	String module();
	List<PermissionDefinition> permissions();
}
