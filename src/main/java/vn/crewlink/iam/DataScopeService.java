package vn.crewlink.iam;

import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Scope luôn lấy lại từ DB để việc thu hồi quyền có hiệu lực với JWT còn sống. */
@Service
public class DataScopeService {
	public record Grant(String type, UUID scopeId, UUID employeeId) {}
	private final JdbcTemplate jdbc;

	public DataScopeService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public void requireCompany(String permission, UUID tenantId) {
		if (grants(permission).stream().noneMatch(g -> g.type().equals("COMPANY")
				&& (g.scopeId() == null || (tenantId != null && g.scopeId().equals(tenantId))))) {
			throw new AccessDeniedException("Cần quyền quản lý trong phạm vi công ty");
		}
	}

	@Transactional(readOnly = true)
	public List<Grant> grants(String permission) {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !authentication.isAuthenticated()) return List.of();
		UUID userId;
		try { userId = UUID.fromString(authentication.getName()); }
		catch (IllegalArgumentException ex) { return List.of(); }
		return jdbc.query("""
				SELECT DISTINCT a.scope_type, a.scope_id, u.employee_id
				FROM role_assignments a JOIN users u ON u.id = a.user_id
				JOIN role_permissions rp ON rp.role_id = a.role_id
				JOIN permissions p ON p.id = rp.permission_id
				WHERE u.id = ? AND u.status = 'ACTIVE' AND p.code = ?
				AND a.valid_from <= CURRENT_DATE AND (a.valid_to IS NULL OR a.valid_to > CURRENT_DATE)
				""", (rs, n) -> new Grant(rs.getString(1), rs.getObject(2, UUID.class),
					rs.getObject(3, UUID.class)), userId, permission);
	}
}
