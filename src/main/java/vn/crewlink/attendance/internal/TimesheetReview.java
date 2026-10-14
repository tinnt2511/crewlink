package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Trạng thái xác nhận bảng công của một đơn vị trong tháng; tạo lười khi có thao tác đầu tiên. */
@Entity
@Table(name = "attendance_timesheet_reviews")
class TimesheetReview extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "org_unit_id", nullable = false) private UUID orgUnitId;
	@Column(nullable = false) private int year;
	@Column(nullable = false) private int month;
	@Column(nullable = false, length = 20) private String status = "PENDING_TEAM";
	@Column(name = "team_confirmed_by") private UUID teamConfirmedBy;
	@Column(name = "team_confirmed_at") private Instant teamConfirmedAt;
	@Column(name = "team_on_behalf_reason", length = 500) private String teamOnBehalfReason;
	@Column(name = "manager_confirmed_by") private UUID managerConfirmedBy;
	@Column(name = "manager_confirmed_at") private Instant managerConfirmedAt;
	@Column(name = "manager_on_behalf_reason", length = 500) private String managerOnBehalfReason;
	@Column(name = "data_hash", length = 64) private String dataHash;
	@Column(name = "dispute_until") private Instant disputeUntil;
	@Column(name = "returned_by") private UUID returnedBy;
	@Column(name = "return_reason", length = 500) private String returnReason;
	protected TimesheetReview() {}
	TimesheetReview(UUID tenantId, UUID orgUnitId, int year, int month) {
		this.tenantId = tenantId; this.orgUnitId = orgUnitId; this.year = year; this.month = month;
	}
	void teamConfirm(UUID user, String onBehalf, String hash, Instant disputeUntil) {
		status = "TEAM_CONFIRMED"; teamConfirmedBy = user; teamConfirmedAt = Instant.now(); teamOnBehalfReason = onBehalf;
		dataHash = hash; this.disputeUntil = disputeUntil; returnedBy = null; returnReason = null;
		managerConfirmedBy = null; managerConfirmedAt = null; managerOnBehalfReason = null;
	}
	void managerConfirm(UUID user, String onBehalf) {
		status = "MANAGER_CONFIRMED"; managerConfirmedBy = user; managerConfirmedAt = Instant.now(); managerOnBehalfReason = onBehalf;
	}
	/** Trả về tổ trưởng: xóa xác nhận cũ vì dữ liệu hoặc nhận định đã thay đổi. */
	void reopen(UUID user, String reason) {
		status = "PENDING_TEAM"; returnedBy = user; returnReason = reason; dataHash = null; disputeUntil = null;
		teamConfirmedBy = null; teamConfirmedAt = null; teamOnBehalfReason = null;
		managerConfirmedBy = null; managerConfirmedAt = null; managerOnBehalfReason = null;
	}
	UUID getTenantId() { return tenantId; }
	UUID getOrgUnitId() { return orgUnitId; }
	int getYear() { return year; }
	int getMonth() { return month; }
	String getStatus() { return status; }
	UUID getTeamConfirmedBy() { return teamConfirmedBy; }
	Instant getTeamConfirmedAt() { return teamConfirmedAt; }
	UUID getManagerConfirmedBy() { return managerConfirmedBy; }
	Instant getManagerConfirmedAt() { return managerConfirmedAt; }
	String getDataHash() { return dataHash; }
	Instant getDisputeUntil() { return disputeUntil; }
	String getReturnReason() { return returnReason; }
}
