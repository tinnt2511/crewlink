package vn.crewlink.iam;

import java.util.Set;

/** Dữ liệu tham chiếu, không chứa tài khoản hay quyền gán trực tiếp cho user. */
public record PermissionDefinition(String code, String name, Set<String> roles) {
	public PermissionDefinition {
		if (code == null || !code.matches("[A-Z][A-Z0-9_]{0,99}") || name == null || name.isBlank() || name.length() > 255) {
			throw new IllegalArgumentException("Invalid permission definition: " + code);
		}
		roles = Set.copyOf(roles);
		if (roles.stream().anyMatch(role -> !role.matches("[A-Z][A-Z0-9_]{0,49}"))) {
			throw new IllegalArgumentException("Invalid role code for " + code);
		}
	}
}
