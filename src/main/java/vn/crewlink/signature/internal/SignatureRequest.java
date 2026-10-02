package vn.crewlink.signature.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "signature_requests")
class SignatureRequest extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "document_type", nullable = false, length = 80) private String documentType;
	@Column(name = "document_id", nullable = false) private UUID documentId;
	@Column(name = "unsigned_file_id", nullable = false) private UUID unsignedFileId;
	@Column(name = "signed_file_id") private UUID signedFileId;
	@Column(name = "signer_user_id", nullable = false) private UUID signerUserId;
	@Column(name = "provider_code", nullable = false, length = 80) private String providerCode;
	@Column(name = "provider_ref", nullable = false) private String providerRef;
	@Column(name = "unsigned_sha256", nullable = false, length = 64) private String unsignedSha256;
	@Column(name = "signed_sha256", length = 64) private String signedSha256;
	@Column(nullable = false, length = 20) private String status;
	@Column(name = "completed_at") private Instant completedAt;
	protected SignatureRequest() {}
	SignatureRequest(UUID tenantId, String documentType, UUID documentId, UUID unsignedFileId,
			UUID signerUserId, String providerCode, String providerRef, String unsignedSha256) {
		this.tenantId = tenantId; this.documentType = documentType; this.documentId = documentId;
		this.unsignedFileId = unsignedFileId; this.signerUserId = signerUserId;
		this.providerCode = providerCode; this.providerRef = providerRef;
		this.unsignedSha256 = unsignedSha256; this.status = "PENDING";
	}
	public UUID getTenantId() { return tenantId; }
	public String getDocumentType() { return documentType; }
	public UUID getDocumentId() { return documentId; }
	public UUID getUnsignedFileId() { return unsignedFileId; }
	public UUID getSignedFileId() { return signedFileId; }
	public UUID getSignerUserId() { return signerUserId; }
	public String getProviderCode() { return providerCode; }
	public String getProviderRef() { return providerRef; }
	public String getUnsignedSha256() { return unsignedSha256; }
	public String getSignedSha256() { return signedSha256; }
	public String getStatus() { return status; }
	public Instant getCompletedAt() { return completedAt; }
	void complete(UUID fileId, String hash, Instant at) {
		this.signedFileId = fileId; this.signedSha256 = hash;
		this.completedAt = at; this.status = "COMPLETED";
	}
}
