package vn.crewlink.attendance.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_month_lines")
class AttendanceMonthLine extends BaseEntity {
	@Column(name = "closure_id", nullable = false) private UUID closureId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "worked_minutes", nullable = false) private int workedMinutes;
	@Column(name = "days_present", nullable = false) private int daysPresent;
	@Column(name = "explanation_days", nullable = false) private int explanationDays;
	protected AttendanceMonthLine() {}
	AttendanceMonthLine(UUID closureId, UUID employeeId, int workedMinutes, int daysPresent, int explanationDays) {
		this.closureId = closureId; this.employeeId = employeeId; this.workedMinutes = workedMinutes;
		this.daysPresent = daysPresent; this.explanationDays = explanationDays;
	}
	public UUID getClosureId() { return closureId; }
	public UUID getEmployeeId() { return employeeId; }
	public int getWorkedMinutes() { return workedMinutes; }
	public int getDaysPresent() { return daysPresent; }
	public int getExplanationDays() { return explanationDays; }
}
