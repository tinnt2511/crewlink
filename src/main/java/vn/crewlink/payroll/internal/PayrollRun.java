package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "payroll_runs")
class PayrollRun extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false) private int year;
	@Column(nullable = false) private int month;
	@Column(nullable = false, length = 10) private String status;
	@Column(name = "standard_days", nullable = false) private BigDecimal standardDays;
	@Column(name = "variance_threshold", nullable = false) private BigDecimal varianceThreshold;
	@Column(name = "calculated_by", nullable = false) private UUID calculatedBy;
	@Column(name = "calculated_at", nullable = false) private Instant calculatedAt;
	@Column(name = "locked_by") private UUID lockedBy;
	@Column(name = "locked_at") private Instant lockedAt;
	protected PayrollRun() {}
	PayrollRun(UUID tenantId, int year, int month, BigDecimal standardDays, BigDecimal varianceThreshold, UUID by) {
		this.tenantId = tenantId; this.year = year; this.month = month; status = "DRAFT";
		recalculate(standardDays, varianceThreshold, by);
	}
	void recalculate(BigDecimal standardDays, BigDecimal varianceThreshold, UUID by) {
		this.standardDays = standardDays; this.varianceThreshold = varianceThreshold;
		this.calculatedBy = by; this.calculatedAt = Instant.now();
	}
	void lock(UUID by) { status = "LOCKED"; lockedBy = by; lockedAt = Instant.now(); }
	UUID getTenantId() { return tenantId; }
	int getYear() { return year; }
	int getMonth() { return month; }
	String getStatus() { return status; }
	BigDecimal getStandardDays() { return standardDays; }
	BigDecimal getVarianceThreshold() { return varianceThreshold; }
	UUID getCalculatedBy() { return calculatedBy; }
	Instant getCalculatedAt() { return calculatedAt; }
	UUID getLockedBy() { return lockedBy; }
	Instant getLockedAt() { return lockedAt; }
}
