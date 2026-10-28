package vn.crewlink.contract.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "contract_documents")
class ContractDocument extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "template_id", nullable = false) private UUID templateId;
	@Column(name = "parent_contract_id") private UUID parentContractId;
	@Column(nullable = false, length = 20) private String kind;
	@Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;
	@Column(name = "effective_to") private LocalDate effectiveTo;
	@Column(nullable = false, length = 30) private String status;
	@Column(name = "generated_file_id", nullable = false) private UUID generatedFileId;
	@Column(name = "signature_request_id") private UUID signatureRequestId;
	@Column(name = "signed_file_id") private UUID signedFileId;
	protected ContractDocument() {}
	ContractDocument(UUID tenantId, UUID employeeId, UUID templateId, UUID parentContractId,
			String kind, LocalDate effectiveFrom, LocalDate effectiveTo, UUID generatedFileId) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.templateId = templateId;
		this.parentContractId = parentContractId; this.kind = kind; this.effectiveFrom = effectiveFrom;
		this.effectiveTo = effectiveTo; this.generatedFileId = generatedFileId; this.status = "DRAFT";
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getEmployeeId() { return employeeId; }
	public UUID getTemplateId() { return templateId; }
	public UUID getParentContractId() { return parentContractId; }
	public String getKind() { return kind; }
	public LocalDate getEffectiveFrom() { return effectiveFrom; }
	public LocalDate getEffectiveTo() { return effectiveTo; }
	public String getStatus() { return status; }
	public UUID getGeneratedFileId() { return generatedFileId; }
	public UUID getSignatureRequestId() { return signatureRequestId; }
	public UUID getSignedFileId() { return signedFileId; }
	void pendingSignature(UUID requestId) { this.signatureRequestId = requestId; this.status = "PENDING_SIGNATURE"; }
	void signed(UUID fileId) { this.signedFileId = fileId; this.status = "SIGNED"; }
	/** Ký tay ngoài hệ thống: bản tạo ra được coi là bản ký, không qua nhà cung cấp ký số. */
	void signedManually() { this.signedFileId = generatedFileId; this.status = "SIGNED"; }
	void cancel() { this.status = "CANCELLED"; }
}
