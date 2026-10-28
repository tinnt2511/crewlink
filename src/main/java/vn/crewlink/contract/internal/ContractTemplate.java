package vn.crewlink.contract.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "contract_templates")
class ContractTemplate extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 80) private String code;
	@Column(nullable = false) private int version;
	@Column(nullable = false) private String name;
	@Column(nullable = false, columnDefinition = "text") private String body;
	@Column(name = "term_months") private Integer termMonths;
	protected ContractTemplate() {}
	ContractTemplate(UUID tenantId, String code, int version, String name, String body) {
		this.tenantId = tenantId; this.code = code; this.version = version; this.name = name; this.body = body;
	}
	void termMonths(Integer months) { this.termMonths = months; }
	public Integer getTermMonths() { return termMonths; }
	public UUID getTenantId() { return tenantId; }
	public String getCode() { return code; }
	public int getVersion() { return version; }
	public String getName() { return name; }
	public String getBody() { return body; }
}
