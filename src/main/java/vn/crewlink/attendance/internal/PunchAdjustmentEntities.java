package vn.crewlink.attendance.internal;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Siêu dữ liệu của log nhập tay: ai nhập, vì sao, và (khi sửa) log nào bị thay thế. */
@Entity
@Table(name = "attendance_manual_entries")
class ManualPunchEntry extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "punch_id", nullable = false) private UUID punchId;
	@Column(name = "replaces_punch_id") private UUID replacesPunchId;
	@Column(nullable = false, length = 500) private String reason;
	@Column(name = "created_by", nullable = false) private UUID createdBy;
	protected ManualPunchEntry() {}
	ManualPunchEntry(UUID tenantId, UUID punchId, UUID replacesPunchId, String reason, UUID createdBy) {
		this.tenantId = tenantId; this.punchId = punchId; this.replacesPunchId = replacesPunchId; this.reason = reason; this.createdBy = createdBy;
	}
}

/** Bản ghi hủy một log (không xóa log gốc). */
@Entity
@Table(name = "attendance_punch_voids")
class PunchVoid extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "punch_id", nullable = false) private UUID punchId;
	@Column(nullable = false, length = 500) private String reason;
	@Column(name = "voided_by", nullable = false) private UUID voidedBy;
	protected PunchVoid() {}
	PunchVoid(UUID tenantId, UUID punchId, String reason, UUID voidedBy) {
		this.tenantId = tenantId; this.punchId = punchId; this.reason = reason; this.voidedBy = voidedBy;
	}
}
