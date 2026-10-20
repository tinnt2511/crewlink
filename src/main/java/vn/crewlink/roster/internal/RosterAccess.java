package vn.crewlink.roster.internal;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;

@Component
class RosterAccess {
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	RosterAccess(DataScopeService scopes, EmployeeQuery employees) { this.scopes = scopes; this.employees = employees; }
	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }
	/** Quản lý công ty, hoặc chính nhân viên đó (SELF) — dùng cho nguyện vọng đổi ca cá nhân. */
	void requireEmployee(String permission, UUID tenantId, UUID employeeId) {
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		if (scopes.grants(permission).stream().noneMatch(grant ->
				grant.type().equals("COMPANY") && (grant.scopeId() == null || tenantId.equals(grant.scopeId()))
					|| grant.type().equals("SELF") && employeeId.equals(grant.employeeId())))
			throw new AccessDeniedException("Không được thao tác cho nhân viên này");
	}
}
