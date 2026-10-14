package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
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
	@Column(name = "late_minutes", nullable = false) private int lateMinutes;
	@Column(name = "early_minutes", nullable = false) private int earlyMinutes;
	@Column(name = "night_minutes", nullable = false) private int nightMinutes;
	@Column(name = "ot_weekday_minutes", nullable = false) private int otWeekdayMinutes;
	@Column(name = "ot_rest_minutes", nullable = false) private int otRestMinutes;
	@Column(name = "ot_holiday_minutes", nullable = false) private int otHolidayMinutes;
	@Column(name = "paid_leave_days", nullable = false) private BigDecimal paidLeaveDays = BigDecimal.ZERO;
	@Column(name = "absent_days", nullable = false) private int absentDays;
	protected AttendanceMonthLine() {}
	AttendanceMonthLine(UUID closureId, UUID employeeId, int workedMinutes, int daysPresent, int explanationDays) {
		this.closureId = closureId; this.employeeId = employeeId; this.workedMinutes = workedMinutes;
		this.daysPresent = daysPresent; this.explanationDays = explanationDays;
	}
	/** Tổng hợp từ công ngày lúc chốt; đóng băng cùng bảng công để lương không đọc công ngày trực tiếp. */
	void aggregate(DailyAttendanceService.Totals t) {
		lateMinutes = t.late(); earlyMinutes = t.early(); nightMinutes = t.night(); otWeekdayMinutes = t.otWeekday();
		otRestMinutes = t.otRest(); otHolidayMinutes = t.otHoliday(); paidLeaveDays = t.paidLeaveDays(); absentDays = t.absentDays();
	}
	public UUID getClosureId() { return closureId; }
	public UUID getEmployeeId() { return employeeId; }
	public int getWorkedMinutes() { return workedMinutes; }
	public int getDaysPresent() { return daysPresent; }
	public int getExplanationDays() { return explanationDays; }
	public int getLateMinutes() { return lateMinutes; }
	public int getEarlyMinutes() { return earlyMinutes; }
	public int getNightMinutes() { return nightMinutes; }
	public int getOtWeekdayMinutes() { return otWeekdayMinutes; }
	public int getOtRestMinutes() { return otRestMinutes; }
	public int getOtHolidayMinutes() { return otHolidayMinutes; }
	public BigDecimal getPaidLeaveDays() { return paidLeaveDays; }
	public int getAbsentDays() { return absentDays; }
}
