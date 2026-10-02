package vn.crewlink.attendance.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_schedules")
class ShiftSchedule extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "work_site_id") private UUID workSiteId;
	@Column(name = "shift_pattern_id", nullable = false) private UUID shiftPatternId;
	@Column(name = "work_date", nullable = false) private LocalDate workDate;
	protected ShiftSchedule() {}
	ShiftSchedule(UUID tenantId, UUID employeeId, UUID workSiteId, UUID shiftPatternId, LocalDate workDate) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.workSiteId = workSiteId;
		this.shiftPatternId = shiftPatternId; this.workDate = workDate;
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getEmployeeId() { return employeeId; }
	public UUID getWorkSiteId() { return workSiteId; }
	public UUID getShiftPatternId() { return shiftPatternId; }
	public LocalDate getWorkDate() { return workDate; }
}
