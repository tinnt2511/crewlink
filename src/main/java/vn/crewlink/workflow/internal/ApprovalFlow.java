package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "approval_flows")
class ApprovalFlow extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;
	@Column(name = "document_type", nullable = false, updatable = false, length = 80)
	private String documentType;
	@Column(nullable = false, updatable = false)
	private int version;
	@Column(nullable = false, length = 20)
	private String status = "DRAFT";
	@Column(name = "effective_from")
	private LocalDate effectiveFrom;
	@Column(name = "effective_to")
	private LocalDate effectiveTo;
	protected ApprovalFlow() {}
	ApprovalFlow(UUID tenantId, String documentType, int version) {
		this.tenantId = tenantId; this.documentType = documentType; this.version = version;
	}
	void activate(LocalDate date) { status = "ACTIVE"; effectiveFrom = date; }
	void retire(LocalDate date) { status = "RETIRED"; effectiveTo = date; }
	public UUID getTenantId() { return tenantId; }
	public String getDocumentType() { return documentType; }
	public int getVersion() { return version; }
	public String getStatus() { return status; }
	public LocalDate getEffectiveFrom() { return effectiveFrom; }
	public LocalDate getEffectiveTo() { return effectiveTo; }
}
