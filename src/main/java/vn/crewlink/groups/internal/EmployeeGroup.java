package vn.crewlink.groups.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Tên bảng tránh từ khoá GROUPS của PostgreSQL; xoá mềm để sự kiện cũ vẫn tra được nhóm gốc. */
@Entity
@Table(name = "employee_groups")
class EmployeeGroup extends BaseEntity {
	@Column(nullable = false) private UUID tenantId;
	@Column(nullable = false) private String name;
	private String description;
	@Column(nullable = false) private String type;
	@Column(nullable = false) private String visibility;
	private UUID parentId;
	@Column(nullable = false) private UUID createdBy;
	private Instant deletedAt;

	protected EmployeeGroup() {}

	EmployeeGroup(UUID tenantId, String name, String description, String type, String visibility, UUID parentId, UUID createdBy) {
		this.tenantId = tenantId; this.name = name; this.description = description; this.type = type;
		this.visibility = visibility; this.parentId = parentId; this.createdBy = createdBy;
	}

	void update(String name, String description, String visibility) {
		if (name != null) this.name = name;
		if (description != null) this.description = description;
		if (visibility != null) this.visibility = visibility;
	}

	/** Đổi nhóm cha (null = đưa lên gốc). Kiểm tra vòng và độ sâu nằm ở service. */
	void moveTo(UUID parentId) { this.parentId = parentId; }

	void softDelete(Instant at) { this.deletedAt = at; }
	boolean isPrivate() { return "PRIVATE".equals(visibility); }

	public UUID getTenantId() { return tenantId; }
	public String getName() { return name; }
	public String getDescription() { return description; }
	public String getType() { return type; }
	public String getVisibility() { return visibility; }
	public UUID getParentId() { return parentId; }
	public UUID getCreatedBy() { return createdBy; }
	public Instant getDeletedAt() { return deletedAt; }
}
