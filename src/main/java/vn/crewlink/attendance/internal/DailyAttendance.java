package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.crewlink.platform.BaseEntity;

/** Kết quả engine công ngày; chỉ ghi bởi {@link DailyAttendanceService}, không có API sửa trực tiếp. */
@Entity
@Table(name = "attendance_daily")
class DailyAttendance extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "work_date", nullable = false) private LocalDate workDate;
	@Column(name = "shift_pattern_id") private UUID shiftPatternId;
	@Column(name = "day_type", nullable = false, length = 10) private String dayType;
	@Column(nullable = false, length = 12) private String status;
	@Column(name = "work_code", nullable = false, length = 10) private String workCode;
	@Column(name = "first_in") private Instant firstIn;
	@Column(name = "last_out") private Instant lastOut;
	@Column(name = "worked_minutes", nullable = false) private int workedMinutes;
	@Column(name = "late_minutes", nullable = false) private int lateMinutes;
	@Column(name = "early_minutes", nullable = false) private int earlyMinutes;
	@Column(name = "night_minutes", nullable = false) private int nightMinutes;
	@Column(name = "ot_weekday_minutes", nullable = false) private int otWeekdayMinutes;
	@Column(name = "ot_rest_minutes", nullable = false) private int otRestMinutes;
	@Column(name = "ot_holiday_minutes", nullable = false) private int otHolidayMinutes;
	@Column(name = "paid_units", nullable = false) private BigDecimal paidUnits;
	@JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private List<String> anomalies;
	@Column(name = "calc_version", nullable = false) private int calcVersion;
	protected DailyAttendance() {}
	DailyAttendance(UUID tenantId, UUID employeeId, LocalDate workDate) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.workDate = workDate;
	}
	void apply(UUID shiftPatternId, String dayType, DailyCalculator.Result r) {
		this.shiftPatternId = shiftPatternId; this.dayType = dayType; status = r.status(); workCode = r.workCode();
		firstIn = r.firstIn(); lastOut = r.lastOut(); workedMinutes = r.workedMinutes(); lateMinutes = r.lateMinutes();
		earlyMinutes = r.earlyMinutes(); nightMinutes = r.nightMinutes(); otWeekdayMinutes = r.otWeekdayMinutes();
		otRestMinutes = r.otRestMinutes(); otHolidayMinutes = r.otHolidayMinutes(); paidUnits = r.paidUnits();
		anomalies = r.anomalies(); calcVersion = DailyCalculator.VERSION;
	}
	UUID getEmployeeId() { return employeeId; }
	LocalDate getWorkDate() { return workDate; }
	UUID getShiftPatternId() { return shiftPatternId; }
	String getDayType() { return dayType; }
	String getStatus() { return status; }
	String getWorkCode() { return workCode; }
	Instant getFirstIn() { return firstIn; }
	Instant getLastOut() { return lastOut; }
	int getWorkedMinutes() { return workedMinutes; }
	int getLateMinutes() { return lateMinutes; }
	int getEarlyMinutes() { return earlyMinutes; }
	int getNightMinutes() { return nightMinutes; }
	int getOtWeekdayMinutes() { return otWeekdayMinutes; }
	int getOtRestMinutes() { return otRestMinutes; }
	int getOtHolidayMinutes() { return otHolidayMinutes; }
	BigDecimal getPaidUnits() { return paidUnits; }
	List<String> getAnomalies() { return anomalies; }
}
