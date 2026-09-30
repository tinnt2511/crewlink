package vn.crewlink.organization.internal.unit;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Node tổ chức (công ty/chi nhánh/phòng ban/tổ). Chi tiết theo thời gian nằm ở {@link OrgUnitVersion}. */
@Entity
@Table(name = "org_units")
public class OrgUnit extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(nullable = false, length = 50)
	private String code;

	protected OrgUnit() {
	}

	public OrgUnit(UUID tenantId, String code) {
		this.tenantId = tenantId;
		this.code = code;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getCode() {
		return code;
	}
}
