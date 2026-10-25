package vn.crewlink.payroll.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.DataScopeService;

@Component
class PayrollAccess {
	private final DataScopeService scopes;
	PayrollAccess(DataScopeService scopes) { this.scopes = scopes; }
	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }
	/** COMPANY, SELF hoặc nhân viên thuộc cây tổ chức người này quản lý trong khoảng ngày [from, to]. */
	void requireEmployee(String permission, UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		if (!scopes.canAccess(permission, tenantId, employeeId, from, to)) throw new AccessDeniedException("Không được xem lương của nhân viên");
	}
	DataScopeService.Visible visible(String permission, UUID tenantId, LocalDate from, LocalDate to) {
		return scopes.visible(permission, tenantId, from, to);
	}
	UUID userId() {
		try { return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName()); }
		catch (RuntimeException ex) { throw new AccessDeniedException("Cần đăng nhập"); }
	}
	/** Nhân viên gắn với tài khoản, lấy từ grant của permission — không tin ID do client gửi. */
	UUID ownEmployee(String permission) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên"));
	}
}
