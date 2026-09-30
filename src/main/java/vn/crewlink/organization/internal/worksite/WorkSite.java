package vn.crewlink.organization.internal.worksite;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import vn.crewlink.platform.BaseEntity;

/** Công trình/địa điểm: địa chỉ, toạ độ và bán kính geofence cho chấm công. */
@Entity
@Table(name = "work_sites")
public class WorkSite extends BaseEntity {

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(nullable = false)
	private String name;

	private String address;

	private BigDecimal lat;

	private BigDecimal lng;

	@Column(name = "radius_m")
	private Integer radiusM;

	@Column(nullable = false, length = 30)
	private String status = "ACTIVE";

	protected WorkSite() {
	}

	public WorkSite(UUID tenantId, String name, String address, BigDecimal lat, BigDecimal lng, Integer radiusM) {
		this.tenantId = tenantId;
		this.name = name;
		this.address = address;
		this.lat = lat;
		this.lng = lng;
		this.radiusM = radiusM;
	}

	public void updateDetails(String name, String address, BigDecimal lat, BigDecimal lng, Integer radiusM, String status) {
		this.name = name;
		this.address = address;
		this.lat = lat;
		this.lng = lng;
		this.radiusM = radiusM;
		if (status != null && !status.isBlank()) {
			this.status = status;
		}
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public String getName() {
		return name;
	}

	public String getAddress() {
		return address;
	}

	public BigDecimal getLat() {
		return lat;
	}

	public BigDecimal getLng() {
		return lng;
	}

	public Integer getRadiusM() {
		return radiusM;
	}

	public String getStatus() {
		return status;
	}
}
