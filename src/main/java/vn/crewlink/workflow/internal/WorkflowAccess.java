package vn.crewlink.workflow.internal;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.workflow.WorkflowPermissions;

@Service
class WorkflowAccess {
	private final DataScopeService scopes;
	private final JdbcTemplate jdbc;
	WorkflowAccess(DataScopeService scopes, JdbcTemplate jdbc) { this.scopes = scopes; this.jdbc = jdbc; }
	UUID userId() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !auth.isAuthenticated()) throw new AccessDeniedException("Cần đăng nhập");
		try { return UUID.fromString(auth.getName()); }
		catch (IllegalArgumentException ex) { throw new AccessDeniedException("Tài khoản không hợp lệ"); }
	}
	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }
	boolean canCompany(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().anyMatch(grant -> grant.type().equals("COMPANY")
				&& (grant.scopeId() == null || grant.scopeId().equals(tenantId)));
	}
	void requireActorInTenant(String permission, UUID tenantId) {
		boolean permitted = scopes.grants(permission).stream().anyMatch(grant ->
				(grant.type().equals("COMPANY") && (grant.scopeId() == null || grant.scopeId().equals(tenantId)))
						|| (grant.employeeId() != null && belongsToTenant(grant.employeeId(), tenantId)));
		if (!permitted) throw new AccessDeniedException("Ngoài phạm vi công ty được cấp quyền");
	}
	void requireEligibleApprover(UUID userId, UUID tenantId) {
		if (!isEligibleApprover(userId, tenantId)) throw new IllegalArgumentException("Người duyệt không có quyền trong công ty");
	}
	boolean isEligibleApprover(UUID userId, UUID tenantId) {
		Integer count = jdbc.queryForObject("""
				SELECT count(*) FROM users u
				JOIN role_assignments ra ON ra.user_id = u.id
				JOIN role_permissions rp ON rp.role_id = ra.role_id
				JOIN permissions p ON p.id = rp.permission_id
				WHERE u.id = ? AND u.status = 'ACTIVE' AND p.code = ?
				AND ra.valid_from <= CURRENT_DATE AND (ra.valid_to IS NULL OR ra.valid_to > CURRENT_DATE)
				AND ((ra.scope_type = 'COMPANY' AND (ra.scope_id IS NULL OR ra.scope_id = ?))
				     OR EXISTS (SELECT 1 FROM employees e WHERE e.id = u.employee_id AND e.tenant_id = ?))
				""", Integer.class, userId, WorkflowPermissions.WORKFLOW_APPROVE, tenantId, tenantId);
		return count != null && count > 0;
	}
	private boolean belongsToTenant(UUID employeeId, UUID tenantId) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM employees WHERE id = ? AND tenant_id = ?",
				Integer.class, employeeId, tenantId);
		return count != null && count > 0;
	}
}
