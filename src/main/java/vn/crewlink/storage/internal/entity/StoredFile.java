package vn.crewlink.storage.internal.entity;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;
import vn.crewlink.storage.FileAccessType;
import vn.crewlink.storage.FileCategory;

@Entity
@Table(name = "stored_files")
public class StoredFile extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "object_key", nullable = false, unique = true, length = 500)
	private String objectKey;

	@Column(nullable = false)
	private String filename;

	@Column(name = "content_type", nullable = false, length = 100)
	private String contentType;

	@Column(name = "size_bytes", nullable = false)
	private long sizeBytes;

	@Enumerated(EnumType.STRING)
	@Column(name = "access_type", nullable = false, length = 30)
	private FileAccessType accessType = FileAccessType.PUBLIC_READ;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private FileCategory category = FileCategory.DOCUMENT;

	@Column(name = "thumbnail_key", length = 500)
	private String thumbnailKey;

	@Column(name = "storage_type", nullable = false, length = 20)
	private String storageType = "LOCAL";

	@Column(nullable = false, length = 30)
	private String status = "AVAILABLE";

	@Column(name = "created_by")
	private UUID createdBy;

	@Column(name = "owner_module", length = 80)
	private String ownerModule;

	@Column(name = "owner_record_id")
	private UUID ownerRecordId;

	protected StoredFile() {
	}

	public StoredFile(
			UUID tenantId,
			String objectKey,
			String filename,
			String contentType,
			long sizeBytes,
			FileAccessType accessType,
			FileCategory category,
			String thumbnailKey,
			String storageType,
			UUID createdBy
	) {
		this.tenantId = tenantId;
		this.objectKey = objectKey;
		this.filename = filename;
		this.contentType = contentType;
		this.sizeBytes = sizeBytes;
		this.accessType = accessType;
		this.category = category;
		this.thumbnailKey = thumbnailKey;
		this.storageType = storageType;
		this.createdBy = createdBy;
		this.status = "AVAILABLE";
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getObjectKey() {
		return objectKey;
	}

	public String getFilename() {
		return filename;
	}

	public String getContentType() {
		return contentType;
	}

	public long getSizeBytes() {
		return sizeBytes;
	}

	public FileAccessType getAccessType() {
		return accessType;
	}

	public FileCategory getCategory() {
		return category;
	}

	public String getThumbnailKey() {
		return thumbnailKey;
	}

	public void setThumbnailKey(String thumbnailKey) {
		this.thumbnailKey = thumbnailKey;
	}

	public String getStorageType() {
		return storageType;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}

	public UUID getCreatedBy() {
		return createdBy;
	}

	public String getOwnerModule() { return ownerModule; }
	public UUID getOwnerRecordId() { return ownerRecordId; }
	public void bind(String module, UUID recordId) {
		if (ownerModule != null || ownerRecordId != null) throw new IllegalStateException("Tệp đã được liên kết");
		this.ownerModule = module; this.ownerRecordId = recordId;
	}
}
