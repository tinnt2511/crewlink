package vn.crewlink.employee.internal;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.shared.BaseEntity;

/**
 * Phòng ban, vị trí, công trình, quản lý trực tiếp của một nhân viên tại một
 * khoảng thời gian. {@code assignment_type}: {@code PRIMARY} (chính thức)
 * hoặc {@code TEMPORARY_TRANSFER} (điều động tạm).
 * <p>
 * Mỗi nhân viên chỉ có một assignment hiệu lực tại một ngày — không kiêm
 * nhiệm nhiều công trình (exclusion constraint ở migration Flyway).
 */
@Entity
@Table(name = "employee_assignments")
public class EmployeeAssignment extends BaseEntity {

	@Column(name = "employee_id", nullable = false)
	private UUID employeeId;

	@Column(name = "org_unit_id", nullable = false)
	private UUID orgUnitId;

	@Column(name = "position_id", nullable = false)
	private UUID positionId;

	@Column(name = "work_site_id")
	private UUID workSiteId;

	@Column(name = "manager_id")
	private UUID managerId;

	@Column(name = "assignment_type", nullable = false, length = 30)
	private String assignmentType;

	@Column(name = "is_primary", nullable = false)
	private boolean primary = true;

	@Column(name = "effective_from", nullable = false)
	private LocalDate effectiveFrom;

	@Column(name = "effective_to")
	private LocalDate effectiveTo;

	private String reason;

	protected EmployeeAssignment() {
	}

	public EmployeeAssignment(UUID employeeId, UUID orgUnitId, UUID positionId, UUID workSiteId, UUID managerId,
			String assignmentType, LocalDate effectiveFrom, String reason) {
		this.employeeId = employeeId;
		this.orgUnitId = orgUnitId;
		this.positionId = positionId;
		this.workSiteId = workSiteId;
		this.managerId = managerId;
		this.assignmentType = assignmentType;
		this.effectiveFrom = effectiveFrom;
		this.reason = reason;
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

	public boolean isPrimary() {
		return primary;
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
}
