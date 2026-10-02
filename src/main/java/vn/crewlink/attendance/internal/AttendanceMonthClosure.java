package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_month_closures")
class AttendanceMonthClosure extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false) private int year;
	@Column(nullable = false) private int month;
	@Column(name = "closed_by", nullable = false) private UUID closedBy;
	@Column(name = "closed_at", nullable = false) private Instant closedAt;
	@Column(name = "punch_count", nullable = false) private int punchCount;
	protected AttendanceMonthClosure() {}
	AttendanceMonthClosure(UUID tenantId, int year, int month, UUID closedBy, int punchCount) {
		this.tenantId = tenantId; this.year = year; this.month = month;
		this.closedBy = closedBy; this.punchCount = punchCount; this.closedAt = Instant.now();
	}
	public UUID getTenantId() { return tenantId; }
	public int getYear() { return year; }
	public int getMonth() { return month; }
	public UUID getClosedBy() { return closedBy; }
	public Instant getClosedAt() { return closedAt; }
	public int getPunchCount() { return punchCount; }
}
