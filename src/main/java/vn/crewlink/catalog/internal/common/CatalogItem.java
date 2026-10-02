package vn.crewlink.catalog.internal.common;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "catalog_items")
class CatalogItem extends BaseEntity {
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 30)
	private CatalogKind kind;
	@Column(nullable = false, updatable = false, length = 50)
	private String code;
	@Column(nullable = false)
	private String name;
	@Column(name = "holiday_date")
	private LocalDate holidayDate;
	@Column(name = "shift_start")
	private LocalTime shiftStart;
	@Column(name = "shift_end")
	private LocalTime shiftEnd;
	@Column(nullable = false)
	private boolean active = true;

	protected CatalogItem() {}
	CatalogItem(UUID tenantId, CatalogItemRequest request) {
		this.tenantId = tenantId; this.kind = request.kind(); this.code = request.code().trim();
		update(request);
	}
	void update(CatalogItemRequest request) {
		name = request.name().trim(); holidayDate = request.holidayDate();
		shiftStart = request.shiftStart(); shiftEnd = request.shiftEnd(); active = request.active();
	}
	public UUID getTenantId() { return tenantId; }
	public CatalogKind getKind() { return kind; }
	public String getCode() { return code; }
	public String getName() { return name; }
	public LocalDate getHolidayDate() { return holidayDate; }
	public LocalTime getShiftStart() { return shiftStart; }
	public LocalTime getShiftEnd() { return shiftEnd; }
	public boolean isActive() { return active; }
}
