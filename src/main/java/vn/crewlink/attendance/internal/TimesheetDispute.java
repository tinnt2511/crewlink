package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_disputes")
class TimesheetDispute extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "org_unit_id", nullable = false) private UUID orgUnitId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "work_date", nullable = false) private LocalDate workDate;
	@Column(nullable = false, length = 2000) private String reason;
	@Column(nullable = false, length = 10) private String status = "OPEN";
	@Column(name = "resolution_note", length = 1000) private String resolutionNote;
	@Column(name = "resolved_by") private UUID resolvedBy;
	@Column(name = "resolved_at") private Instant resolvedAt;
	protected TimesheetDispute() {}
	TimesheetDispute(UUID tenantId, UUID orgUnitId, UUID employeeId, LocalDate workDate, String reason) {
		this.tenantId = tenantId; this.orgUnitId = orgUnitId; this.employeeId = employeeId; this.workDate = workDate; this.reason = reason;
	}
	void resolve(String outcome, String note, UUID by) {
		status = outcome; resolutionNote = note; resolvedBy = by; resolvedAt = Instant.now();
	}
	UUID getTenantId() { return tenantId; }
	UUID getOrgUnitId() { return orgUnitId; }
	UUID getEmployeeId() { return employeeId; }
	LocalDate getWorkDate() { return workDate; }
	String getReason() { return reason; }
	String getStatus() { return status; }
	String getResolutionNote() { return resolutionNote; }
	Instant getResolvedAt() { return resolvedAt; }
}
