package vn.crewlink.iam;

import java.util.HashSet;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.Comparator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** API đồng bộ do lệnh upgrade gọi; không chạy khi web app khởi động. */
@Service
public class PermissionUpgradeService implements vn.crewlink.platform.UpgradeTask {
	/** ADMIN luôn được cấp permission để có thể quản trị và phân quyền tiếp. */
	private static final String DEFAULT_ADMIN_ROLE = Roles.ADMIN;
	@Override
	public String name() { return "permissions"; }
	private record Entry(String module, PermissionDefinition permission) {}
	private final JdbcTemplate jdbc;
	private final List<PermissionPatch> patches;

	public PermissionUpgradeService(JdbcTemplate jdbc, List<PermissionPatch> patches) {
		this.jdbc = jdbc;
		this.patches = List.copyOf(patches);
	}

	@Transactional
	public int upgrade() {
		if (jdbc.queryForObject("SELECT count(*) FROM roles WHERE code = ?", Integer.class, DEFAULT_ADMIN_ROLE) != 1) {
			throw new IllegalStateException("Required role ADMIN is missing");
		}
		Set<String> codes = new HashSet<>();
		List<Entry> entries = new ArrayList<>();
		for (PermissionPatch patch : patches) {
			if (patch.module() == null || !patch.module().matches("[a-z][a-z0-9_]{0,99}")) {
				throw new IllegalArgumentException("Invalid permissions module: " + patch.module());
			}
			for (PermissionDefinition permission : patch.permissions()) {
				if (!codes.add(permission.code())) throw new IllegalArgumentException("Duplicate permission: " + permission.code());
				Set<String> roles = new HashSet<>(permission.roles());
				roles.add(DEFAULT_ADMIN_ROLE);
				for (String role : roles) {
					if (jdbc.queryForObject("SELECT count(*) FROM roles WHERE code = ?", Integer.class, role) != 1) {
						throw new IllegalArgumentException("Unknown role: " + role + " for " + permission.code());
					}
				}
				entries.add(new Entry(patch.module(), permission));
			}
		}
		entries.sort(Comparator.comparing(entry -> entry.permission().code()));
		for (Entry entry : entries) {
			PermissionDefinition permission = entry.permission();
			int count = jdbc.update("""
					INSERT INTO permissions (id, code, name, module_name)
					VALUES (gen_random_uuid(), ?, ?, ?)
					ON CONFLICT (code) DO UPDATE SET name = EXCLUDED.name,
					module_name = EXCLUDED.module_name, updated_at = now()
					WHERE permissions.module_name IS NULL OR permissions.module_name = EXCLUDED.module_name
					""", permission.code(), permission.name(), entry.module());
			if (count != 1) throw new IllegalArgumentException("Permission belongs to another module: " + permission.code());
			Set<String> roles = new HashSet<>(permission.roles());
			roles.add(DEFAULT_ADMIN_ROLE);
			for (String role : roles) {
				jdbc.update("""
						INSERT INTO role_permissions (role_id, permission_id)
						SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
						WHERE r.code = ? AND p.code = ? ON CONFLICT DO NOTHING
						""", role, permission.code());
			}
		}
		return entries.size();
	}
}
