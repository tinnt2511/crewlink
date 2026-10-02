package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_explanations")
class AttendanceExplanation extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "work_date", nullable = false) private LocalDate workDate;
	@Column(nullable = false, columnDefinition = "text") private String reason;
	@Column(nullable = false, length = 20) private String status;
	@Column(name = "approval_request_id") private UUID approvalRequestId;
	protected AttendanceExplanation() {}
	AttendanceExplanation(UUID tenantId, UUID employeeId, LocalDate workDate, String reason) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.workDate = workDate;
		this.reason = reason; this.status = "PENDING";
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getEmployeeId() { return employeeId; }
	public LocalDate getWorkDate() { return workDate; }
	public String getReason() { return reason; }
	public String getStatus() { return status; }
	public UUID getApprovalRequestId() { return approvalRequestId; }
	void submitted(UUID requestId) { this.approvalRequestId = requestId; }
	void finished(String outcome) { this.status = outcome; }
}
