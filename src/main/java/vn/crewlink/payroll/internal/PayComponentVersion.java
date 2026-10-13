package vn.crewlink.payroll.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Công thức có version + ngày hiệu lực để kỳ cũ tính lại vẫn ra đúng kết quả lịch sử (nguyên tắc 4). */
@Entity
@Table(name = "payroll_component_versions")
class PayComponentVersion extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "component_id", nullable = false) private UUID componentId;
	@Column(nullable = false) private int version;
	@Column(nullable = false, columnDefinition = "text") private String formula;
	@Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;
	@Column(name = "effective_to") private LocalDate effectiveTo;
	@Column(name = "created_by") private UUID createdBy;
	protected PayComponentVersion() {}
	PayComponentVersion(UUID tenantId, UUID componentId, int version, String formula, LocalDate effectiveFrom, UUID createdBy) {
		this.tenantId = tenantId; this.componentId = componentId; this.version = version;
		this.formula = formula; this.effectiveFrom = effectiveFrom; this.createdBy = createdBy;
	}
	void closeAt(LocalDate date) { effectiveTo = date; }
	UUID getComponentId() { return componentId; }
	int getVersion() { return version; }
	String getFormula() { return formula; }
	LocalDate getEffectiveFrom() { return effectiveFrom; }
	LocalDate getEffectiveTo() { return effectiveTo; }
	boolean isEffectiveAt(LocalDate date) {
		return !effectiveFrom.isAfter(date) && (effectiveTo == null || effectiveTo.isAfter(date));
	}
}
