package vn.crewlink.groups.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/**
 * Effective dating cho vai trò trong nhóm: đóng bản ghi cũ rồi mở bản ghi mới,
 * chồng lấn bị exclusion constraint ở DB chặn thay vì kiểm tra ở tầng ứng dụng.
 */
@Entity
@Table(name = "group_member_role_history")
class GroupMemberRoleHistory extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID groupId;
	@Column(nullable = false) private UUID employeeId;
	@Column(nullable = false) private String role;
	@Column(nullable = false) private Instant effectiveFrom;
	private Instant effectiveTo;
	@Column(nullable = false) private UUID changedBy;

	protected GroupMemberRoleHistory() {}

	GroupMemberRoleHistory(UUID tenantId, UUID groupId, UUID employeeId, String role, Instant effectiveFrom, UUID changedBy) {
		this.tenantId = tenantId; this.groupId = groupId; this.employeeId = employeeId; this.role = role;
		this.effectiveFrom = effectiveFrom; this.changedBy = changedBy;
	}

	void closeAt(Instant at) { this.effectiveTo = at; }

	public String getRole() { return role; }
	public Instant getEffectiveFrom() { return effectiveFrom; }
	public Instant getEffectiveTo() { return effectiveTo; }
}
