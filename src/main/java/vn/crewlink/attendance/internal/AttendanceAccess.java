package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.employee.EmployeeQuery;

@Component
class AttendanceAccess {
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	AttendanceAccess(DataScopeService scopes, EmployeeQuery employees) { this.scopes = scopes; this.employees = employees; }
	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }
	/** COMPANY, SELF hoặc nhân viên thuộc cây tổ chức người này quản lý trong khoảng ngày [from, to]. */
	void requireEmployee(String permission, UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		if (!scopes.canAccess(permission, tenantId, employeeId, from, to)) throw new AccessDeniedException("Không được xem công của nhân viên");
	}
	/** Tập nhân viên được xem trong khoảng ngày, để lọc danh sách theo công ty/tổ chức. */
	DataScopeService.Visible visible(String permission, UUID tenantId, LocalDate from, LocalDate to) {
		return scopes.visible(permission, tenantId, from, to);
	}
	UUID userId() {
		try { return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName()); }
		catch (RuntimeException ex) { throw new AccessDeniedException("Cần đăng nhập"); }
	}
	UUID employeeId(String permission) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên"));
	}
	boolean isCompany(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().anyMatch(g -> g.type().equals("COMPANY")
				&& (g.scopeId() == null || tenantId.equals(g.scopeId())));
	}
	java.util.Optional<UUID> optionalEmployeeId(String permission) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId).filter(id -> id != null).findFirst();
	}
}
