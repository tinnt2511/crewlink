package vn.crewlink.leave.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "leave_requests")
class LeaveRequest extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private UUID employeeId;
	@Column(nullable = false) private String kind;
	@Column(nullable = false) private LocalDate startDate;
	@Column(nullable = false) private LocalDate endDate;
	private Integer requestedMinutes;
	@Column(nullable = false) private String reason;
	@Column(nullable = false) private String status = "PENDING";
	private UUID approvalRequestId;
	protected LeaveRequest() {}
	LeaveRequest(UUID tenantId, UUID employeeId, String kind, LocalDate startDate, LocalDate endDate,
			Integer requestedMinutes, String reason) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.kind = kind;
		this.startDate = startDate; this.endDate = endDate; this.requestedMinutes = requestedMinutes; this.reason = reason;
	}
	void submitted(UUID approvalRequestId) { this.approvalRequestId = approvalRequestId; }
	void finish(String outcome) { this.status = outcome; }
	public UUID getTenantId() { return tenantId; }
	public UUID getEmployeeId() { return employeeId; }
	public String getKind() { return kind; }
	public LocalDate getStartDate() { return startDate; }
	public LocalDate getEndDate() { return endDate; }
	public Integer getRequestedMinutes() { return requestedMinutes; }
	public String getReason() { return reason; }
	public String getStatus() { return status; }
	public UUID getApprovalRequestId() { return approvalRequestId; }
}
