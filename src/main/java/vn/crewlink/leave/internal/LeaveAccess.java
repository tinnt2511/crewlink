package vn.crewlink.leave.internal;

import java.time.LocalDate;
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
	/** Nhân viên được nộp đơn: chính người gọi, hoặc nhân viên bất kỳ của công ty khi có quyền tạo thay. */
	UUID submitter(UUID tenantId, UUID requestedEmployeeId) {
		if (requestedEmployeeId == null) return ownEmployee(vn.crewlink.leave.LeavePermissions.LEAVE_REQUEST, tenantId);
		scopes.requireCompany(vn.crewlink.leave.LeavePermissions.LEAVE_REQUEST_ON_BEHALF, tenantId);
		if (!employees.summary(requestedEmployeeId).tenantId().equals(tenantId))
			throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		return requestedEmployeeId;
	}
	/** COMPANY, SELF hoặc nhân viên thuộc cây tổ chức người này quản lý trong khoảng ngày [from, to]. */
	void requireRead(String permission, UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		if (!employees.summary(employeeId).tenantId().equals(tenantId) || !scopes.canAccess(permission, tenantId, employeeId, from, to))
			throw new AccessDeniedException("Không được xem đơn từ của nhân viên");
	}
}
