package vn.crewlink.groups.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Vai trò hiện hành để đọc nhanh; lịch sử vai trò nằm ở {@link GroupMemberRoleHistory}. */
@Entity
@Table(name = "group_members")
class GroupMember extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID groupId;
	@Column(nullable = false) private UUID employeeId;
	@Column(nullable = false) private String role;

	protected GroupMember() {}

	GroupMember(UUID tenantId, UUID groupId, UUID employeeId, String role) {
		this.tenantId = tenantId; this.groupId = groupId; this.employeeId = employeeId; this.role = role;
	}

	void changeRole(String role) { this.role = role; }

	public UUID getTenantId() { return tenantId; }
	public UUID getGroupId() { return groupId; }
	public UUID getEmployeeId() { return employeeId; }
	public String getRole() { return role; }
}
