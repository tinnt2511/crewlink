package vn.crewlink.payroll.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "payroll_components")
class PayComponent extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 60) private String code;
	@Column(nullable = false) private String name;
	@Column(nullable = false, length = 10) private String kind;
	@Column(name = "sort_order", nullable = false) private int sortOrder;
	protected PayComponent() {}
	PayComponent(UUID tenantId, String code, String name, String kind, int sortOrder) {
		this.tenantId = tenantId; this.code = code; this.name = name; this.kind = kind; this.sortOrder = sortOrder;
	}
	UUID getTenantId() { return tenantId; }
	String getCode() { return code; }
	String getName() { return name; }
	String getKind() { return kind; }
	int getSortOrder() { return sortOrder; }
}
