package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/**
 * Phiên bản có hiệu lực của một {@link OrgUnit}: tên, cha, trưởng đơn vị tại
 * một khoảng thời gian. Không chồng lấn hiệu lực trên cùng org_unit_id
 * (exclusion constraint ở migration Flyway).
 */
@Entity
@Table(name = "org_unit_versions")
public class OrgUnitVersion extends BaseEntity {

	@Column(name = "org_unit_id", nullable = false)
	private UUID orgUnitId;

	@Column(name = "parent_id")
	private UUID parentId;

	@Column(nullable = false)
	private String name;

	@Column(name = "head_employee_id")
	private UUID headEmployeeId;

	@Column(name = "effective_from", nullable = false)
	private LocalDate effectiveFrom;

	@Column(name = "effective_to")
	private LocalDate effectiveTo;

	protected OrgUnitVersion() {
	}

	public OrgUnitVersion(UUID orgUnitId, UUID parentId, String name, UUID headEmployeeId, LocalDate effectiveFrom) {
		this.orgUnitId = orgUnitId;
		this.parentId = parentId;
		this.name = name;
		this.headEmployeeId = headEmployeeId;
		this.effectiveFrom = effectiveFrom;
	}

	public void closeAt(LocalDate effectiveTo) {
		this.effectiveTo = effectiveTo;
	}

	public UUID getOrgUnitId() {
		return orgUnitId;
	}

	public UUID getParentId() {
		return parentId;
	}

	public String getName() {
		return name;
	}

	public UUID getHeadEmployeeId() {
		return headEmployeeId;
	}

	public LocalDate getEffectiveFrom() {
		return effectiveFrom;
	}

	public LocalDate getEffectiveTo() {
		return effectiveTo;
	}
}
