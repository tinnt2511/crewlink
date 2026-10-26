package vn.crewlink.attendance.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_punches")
class AttendancePunch extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "work_site_id") private UUID workSiteId;
	@Column(nullable = false, length = 20) private String source;
	@Column(nullable = false, length = 3) private String direction;
	@Column(name = "external_event_id", nullable = false, length = 150) private String externalEventId;
	@Column(name = "occurred_at", nullable = false) private Instant occurredAt;
	@Column(precision = 10, scale = 7) private BigDecimal latitude;
	@Column(precision = 10, scale = 7) private BigDecimal longitude;
	@Column(name = "actor_user_id") private UUID actorUserId;
	@Column(name = "device_id", length = 100) private String deviceId;
	@Column(name = "wifi_bssid", length = 17) private String wifiBssid;
	@Column(name = "kiosk_id") private UUID kioskId;
	protected AttendancePunch() {}
	AttendancePunch(UUID tenantId, UUID employeeId, UUID workSiteId, String source, String direction,
			String externalEventId, Instant occurredAt, BigDecimal latitude, BigDecimal longitude, UUID actorUserId) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.workSiteId = workSiteId;
		this.source = source; this.direction = direction; this.externalEventId = externalEventId;
		this.occurredAt = occurredAt; this.latitude = latitude; this.longitude = longitude;
		this.actorUserId = actorUserId;
	}
	AttendancePunch(UUID tenantId, UUID employeeId, UUID workSiteId, String source, String direction,
			String externalEventId, Instant occurredAt, BigDecimal latitude, BigDecimal longitude, UUID actorUserId,
			String deviceId, String wifiBssid, UUID kioskId) {
		this(tenantId, employeeId, workSiteId, source, direction, externalEventId, occurredAt, latitude, longitude, actorUserId);
		this.deviceId = deviceId; this.wifiBssid = wifiBssid; this.kioskId = kioskId;
	}
	public UUID getTenantId() { return tenantId; }
	public UUID getEmployeeId() { return employeeId; }
	public UUID getWorkSiteId() { return workSiteId; }
	public String getSource() { return source; }
	public String getDirection() { return direction; }
	public String getExternalEventId() { return externalEventId; }
	public Instant getOccurredAt() { return occurredAt; }
	public BigDecimal getLatitude() { return latitude; }
	public BigDecimal getLongitude() { return longitude; }
	public UUID getActorUserId() { return actorUserId; }
	public String getDeviceId() { return deviceId; }
	public String getWifiBssid() { return wifiBssid; }
	public UUID getKioskId() { return kioskId; }
}
