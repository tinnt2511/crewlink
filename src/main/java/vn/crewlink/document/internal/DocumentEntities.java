package vn.crewlink.document.internal;

import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;
import vn.crewlink.platform.BusinessConflictException;

@Entity
@Table(name = "document_groups")
class DocumentGroup extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 50) private String code;
	@Column(nullable = false) private String name;
	@Column(name = "sort_order", nullable = false) private int sortOrder;
	@Column(name = "parent_id") private UUID parentId;
	protected DocumentGroup() {}
	DocumentGroup(UUID tenantId, String code, String name, int sortOrder, UUID parentId) {
		this.tenantId = tenantId; this.code = code; this.name = name; this.sortOrder = sortOrder; this.parentId = parentId;
	}
	UUID getTenantId() { return tenantId; }
	String getCode() { return code; }
	String getName() { return name; }
	int getSortOrder() { return sortOrder; }
	UUID getParentId() { return parentId; }
}

@Entity
@Table(name = "company_documents")
class CompanyDocument extends BaseEntity {
	static final String DRAFT = "DRAFT", ACTIVE = "ACTIVE", EXPIRED = "EXPIRED", SUPERSEDED = "SUPERSEDED", ARCHIVED = "ARCHIVED";
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "group_id", nullable = false) private UUID groupId;
	@Column(nullable = false) private String title;
	@Column(name = "doc_type", length = 100) private String docType;
	@Column(name = "owner_user_id") private UUID ownerUserId;
	@Column(nullable = false, length = 20) private String status = DRAFT;
	@Column(name = "effective_from") private LocalDate effectiveFrom;
	@Column(name = "effective_to") private LocalDate effectiveTo;
	@Column(name = "supersedes_id") private UUID supersedesId;
	@Column(nullable = false) private boolean confidential;
	protected CompanyDocument() {}
	CompanyDocument(UUID tenantId, UUID groupId, String title, String docType, UUID ownerUserId, LocalDate effectiveFrom,
			LocalDate effectiveTo, UUID supersedesId, boolean confidential) {
		this.tenantId = tenantId; this.groupId = groupId; this.title = title; this.docType = docType; this.ownerUserId = ownerUserId;
		this.supersedesId = supersedesId; this.confidential = confidential;
		setPeriod(effectiveFrom, effectiveTo);
	}
	UUID getTenantId() { return tenantId; }
	UUID getGroupId() { return groupId; }
	String getTitle() { return title; }
	String getDocType() { return docType; }
	UUID getOwnerUserId() { return ownerUserId; }
	String getStatus() { return status; }
	LocalDate getEffectiveFrom() { return effectiveFrom; }
	LocalDate getEffectiveTo() { return effectiveTo; }
	UUID getSupersedesId() { return supersedesId; }
	boolean isConfidential() { return confidential; }

	void setPeriod(LocalDate from, LocalDate to) {
		if (from != null && to != null && to.isBefore(from)) throw new IllegalArgumentException("Ngày hết hiệu lực phải sau ngày bắt đầu");
		this.effectiveFrom = from; this.effectiveTo = to;
	}
	void update(String title, String docType, UUID ownerUserId, LocalDate from, LocalDate to, boolean confidential) {
		if (!DRAFT.equals(status) && !ACTIVE.equals(status)) throw new BusinessConflictException("Chỉ sửa được tài liệu nháp hoặc đang hiệu lực");
		this.title = title; this.docType = docType; this.ownerUserId = ownerUserId; this.confidential = confidential;
		setPeriod(from, to);
	}
	/** Kích hoạt cần có ít nhất một tệp và ngày bắt đầu hiệu lực; không kích hoạt tài liệu đã quá hạn. */
	void activate(boolean hasFile, LocalDate today) {
		if (!DRAFT.equals(status)) throw new BusinessConflictException("Chỉ kích hoạt được tài liệu nháp");
		if (!hasFile) throw new BusinessConflictException("Cần tải lên ít nhất một tệp trước khi kích hoạt");
		if (effectiveFrom == null) throw new BusinessConflictException("Cần ngày bắt đầu hiệu lực");
		if (effectiveTo != null && effectiveTo.isBefore(today)) throw new BusinessConflictException("Tài liệu đã quá hạn hiệu lực");
		status = ACTIVE;
	}
	void superseded() {
		if (!ACTIVE.equals(status)) throw new BusinessConflictException("Chỉ thay thế được tài liệu đang hiệu lực");
		status = SUPERSEDED;
	}
	void addFileAllowed() {
		if (ARCHIVED.equals(status) || SUPERSEDED.equals(status)) throw new BusinessConflictException("Không tải thêm tệp cho tài liệu đã lưu trữ hoặc bị thay thế");
	}
}

@Entity
@Table(name = "company_document_files")
class CompanyDocumentFile extends BaseEntity {
	@Column(name = "document_id", nullable = false) private UUID documentId;
	@Column(name = "file_id", nullable = false) private UUID fileId;
	@Column(name = "version_no", nullable = false) private int versionNo;
	@Column(nullable = false) private String filename;
	@Column(name = "uploaded_by") private UUID uploadedBy;
	protected CompanyDocumentFile() {}
	CompanyDocumentFile(UUID documentId, UUID fileId, int versionNo, String filename, UUID uploadedBy) {
		this.documentId = documentId; this.fileId = fileId; this.versionNo = versionNo; this.filename = filename; this.uploadedBy = uploadedBy;
	}
	UUID getDocumentId() { return documentId; }
	UUID getFileId() { return fileId; }
	int getVersionNo() { return versionNo; }
	String getFilename() { return filename; }
	UUID getUploadedBy() { return uploadedBy; }
}
