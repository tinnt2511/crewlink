package vn.crewlink.groups.internal;

import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;

/**
 * Lớp quyền thứ hai (ADR-005): {@code @PreAuthorize} ở controller chỉ biết "có quyền GROUP_*",
 * còn ở đây kiểm tra người gọi là nhân viên của tenant và có vai trò đủ cao trong đúng nhóm.
 */
@Component
class GroupAccess {
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	private final GroupMemberRepository members;

	GroupAccess(DataScopeService scopes, EmployeeQuery employees, GroupMemberRepository members) {
		this.scopes = scopes; this.employees = employees; this.members = members;
	}

	UUID ownEmployee(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null && employees.summary(id).tenantId().equals(tenantId)).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên trong tenant"));
	}

	String requireRole(UUID groupId, UUID employeeId, Set<String> allowed) {
		return members.findByGroupIdAndEmployeeId(groupId, employeeId).map(GroupMember::getRole)
				.filter(allowed::contains)
				.orElseThrow(() -> new AccessDeniedException("Cần vai trò " + allowed + " trong nhóm"));
	}
}
