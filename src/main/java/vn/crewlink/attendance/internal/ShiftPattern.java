package vn.crewlink.attendance.internal;

import java.time.LocalTime;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_shift_patterns")
class ShiftPattern extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 80) private String code;
	@Column(nullable = false) private String name;
	@Column(nullable = false, length = 20) private String mode;
	@Column(name = "shift_start", nullable = false) private LocalTime shiftStart;
	@Column(name = "shift_end", nullable = false) private LocalTime shiftEnd;
	protected ShiftPattern() {}
	ShiftPattern(UUID tenantId, String code, String name, String mode, LocalTime start, LocalTime end) {
		this.tenantId = tenantId; this.code = code; this.name = name; this.mode = mode;
		this.shiftStart = start; this.shiftEnd = end;
	}
	public UUID getTenantId() { return tenantId; }
	public String getCode() { return code; }
	public String getName() { return name; }
	public String getMode() { return mode; }
	public LocalTime getShiftStart() { return shiftStart; }
	public LocalTime getShiftEnd() { return shiftEnd; }
}
