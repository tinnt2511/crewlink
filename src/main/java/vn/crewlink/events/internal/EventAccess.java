package vn.crewlink.events.internal;

import java.time.ZoneId;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.events.EventPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.organization.OrganizationSettings;
import vn.crewlink.platform.SettingService;

/** Người gọi là nhân viên nào của tenant, có quyền quản lý sự kiện toàn công ty không, và múi giờ công ty để tính buổi lặp. */
@Component
class EventAccess {
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	private final SettingService settings;

	EventAccess(DataScopeService scopes, EmployeeQuery employees, SettingService settings) {
		this.scopes = scopes; this.employees = employees; this.settings = settings;
	}

	UUID ownEmployee(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null && employees.summary(id).tenantId().equals(tenantId)).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên trong tenant"));
	}

	boolean companyManager(UUID tenantId) {
		return scopes.grants(EventPermissions.EVENT_COMPANY_MANAGE).stream().anyMatch(g -> "COMPANY".equals(g.type())
				&& (g.scopeId() == null || g.scopeId().equals(tenantId)));
	}

	/** Lặp "hằng ngày 9h" phải giữ 9h theo giờ công ty, không theo UTC. */
	ZoneId zone(UUID tenantId) {
		return ZoneId.of(settings.getTenantSetting(tenantId, OrganizationSettings.COMPANY_TIMEZONE));
	}
}
