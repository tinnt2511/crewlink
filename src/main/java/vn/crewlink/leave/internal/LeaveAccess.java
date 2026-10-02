package vn.crewlink.leave.internal;

import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;

@Component
class LeaveAccess {
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	LeaveAccess(DataScopeService scopes, EmployeeQuery employees) { this.scopes = scopes; this.employees = employees; }
	UUID ownEmployee(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null && employees.summary(id).tenantId().equals(tenantId)).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên trong tenant"));
	}
	void requireRead(String permission, UUID tenantId, UUID employeeId) {
		if (!employees.summary(employeeId).tenantId().equals(tenantId) || scopes.grants(permission).stream().noneMatch(g ->
				g.type().equals("COMPANY") && (g.scopeId() == null || g.scopeId().equals(tenantId))
						|| g.type().equals("SELF") && employeeId.equals(g.employeeId())))
			throw new AccessDeniedException("Không được xem đơn từ của nhân viên");
	}
}
