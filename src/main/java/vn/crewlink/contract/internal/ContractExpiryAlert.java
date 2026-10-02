package vn.crewlink.contract.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "contract_expiry_alerts")
class ContractExpiryAlert extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "contract_id", nullable = false) private UUID contractId;
	@Column(name = "due_on", nullable = false) private LocalDate dueOn;
	protected ContractExpiryAlert() {}
	ContractExpiryAlert(UUID tenantId, UUID contractId, LocalDate dueOn) {
		this.tenantId = tenantId; this.contractId = contractId; this.dueOn = dueOn;
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getContractId() { return contractId; }
	public LocalDate getDueOn() { return dueOn; }
}
