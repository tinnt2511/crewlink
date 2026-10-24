package vn.crewlink.employee.internal.assignment;

import java.time.LocalDate;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/**
 * Quá trình công tác / điều động của một nhân viên. Hiệu lực theo khoảng
 * [{@code effectiveFrom}, {@code effectiveTo}). Không chồng lấn hiệu lực trên
 * cùng {@code employee_id} (exclusion constraint ở migration Flyway).
 */
@Entity
@Table(name = "employee_assignments")
public class EmployeeAssignment extends BaseEntity {
	static final String ACTIVE = "ACTIVE";
	static final String CANCELED = "CANCELED";

	@Column(name = "employee_id", nullable = false)
	private UUID employeeId;

	@Column(name = "org_unit_id", nullable = false)
	private UUID orgUnitId;

	@Column(name = "position_id")
	private UUID positionId;

	@Column(name = "work_site_id")
	private UUID workSiteId;

	@Column(name = "manager_id")
	private UUID managerId;

	@Column(name = "assignment_type", nullable = false, length = 30)
	private String assignmentType;

	@Column(name = "effective_from", nullable = false)
	private LocalDate effectiveFrom;

	@Column(name = "effective_to")
	private LocalDate effectiveTo;

	private String reason;

	@Column(nullable = false, length = 20)
	private String status = ACTIVE;

	@Column(name = "canceled_at")
	private Instant canceledAt;

	@Column(name = "canceled_by")
	private UUID canceledBy;

	@Column(name = "cancellation_reason", length = 500)
	private String cancellationReason;

	protected EmployeeAssignment() {
	}

	public EmployeeAssignment(UUID employeeId, UUID orgUnitId, UUID positionId, UUID workSiteId, UUID managerId,
			String assignmentType, LocalDate effectiveFrom, LocalDate effectiveTo, String reason) {
		this.employeeId = employeeId;
		this.orgUnitId = orgUnitId;
		this.positionId = positionId;
		this.workSiteId = workSiteId;
		this.managerId = managerId;
		this.assignmentType = assignmentType;
		this.effectiveFrom = effectiveFrom;
		this.effectiveTo = effectiveTo;
		this.reason = reason;
	}

	void updateDetails(UUID orgUnitId, UUID positionId, UUID workSiteId, UUID managerId, String assignmentType,
			String reason) {
		if (isCanceled()) {
			throw new IllegalStateException("Không thể sửa lệnh điều động đã hủy");
		}
		this.orgUnitId = orgUnitId;
		this.positionId = positionId;
		this.workSiteId = workSiteId;
		this.managerId = managerId;
		this.assignmentType = assignmentType;
		this.reason = reason;
	}

	void cancel(String reason, UUID actorId, Instant canceledAt) {
		if (isCanceled()) {
			throw new IllegalStateException("Lệnh điều động đã được hủy");
		}
		this.status = "CANCELED";
		this.cancellationReason = reason;
		this.canceledBy = actorId;
		this.canceledAt = canceledAt;
	}

	boolean isCanceled() {
		return CANCELED.equals(status);
	}

	public void closeAt(LocalDate effectiveTo) {
		this.effectiveTo = effectiveTo;
	}

	public UUID getEmployeeId() {
		return employeeId;
	}

	public UUID getOrgUnitId() {
		return orgUnitId;
	}

	public UUID getPositionId() {
		return positionId;
	}

	public UUID getWorkSiteId() {
		return workSiteId;
	}

	public UUID getManagerId() {
		return managerId;
	}

	public String getAssignmentType() {
		return assignmentType;
	}

	public LocalDate getEffectiveFrom() {
		return effectiveFrom;
	}

	public LocalDate getEffectiveTo() {
		return effectiveTo;
	}

	public String getReason() {
		return reason;
	}

	public String getStatus() {
		return status;
	}

	public Instant getCanceledAt() {
		return canceledAt;
	}

	public UUID getCanceledBy() {
		return canceledBy;
	}

	public String getCancellationReason() {
		return cancellationReason;
	}
}
