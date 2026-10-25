package vn.crewlink.groups.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Chỉ nhóm riêng tư mới sinh yêu cầu; unique index một PENDING cho mỗi cặp nhóm–nhân viên. */
@Entity
@Table(name = "group_join_requests")
class GroupJoinRequest extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID groupId;
	@Column(nullable = false) private UUID employeeId;
	@Column(nullable = false) private String status = "PENDING";
	private UUID reviewedBy;
	private Instant reviewedAt;

	protected GroupJoinRequest() {}

	GroupJoinRequest(UUID tenantId, UUID groupId, UUID employeeId) {
		this.tenantId = tenantId; this.groupId = groupId; this.employeeId = employeeId;
	}

	void decide(boolean approve, UUID reviewer, Instant at) {
		this.status = approve ? "APPROVED" : "REJECTED";
		this.reviewedBy = reviewer; this.reviewedAt = at;
	}

	boolean isPending() { return "PENDING".equals(status); }

	public UUID getTenantId() { return tenantId; }
	public UUID getGroupId() { return groupId; }
	public UUID getEmployeeId() { return employeeId; }
	public String getStatus() { return status; }
	public UUID getReviewedBy() { return reviewedBy; }
	public Instant getReviewedAt() { return reviewedAt; }
}
