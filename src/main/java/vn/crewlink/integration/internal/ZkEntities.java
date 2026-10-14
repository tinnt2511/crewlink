package vn.crewlink.integration.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "integration_zk_devices")
class ZkDevice extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "serial_number", nullable = false, length = 60) private String serialNumber;
	@Column(nullable = false) private String name;
	@Column(name = "work_site_id", nullable = false) private UUID workSiteId;
	@Column(name = "direction_mode", nullable = false, length = 12) private String directionMode;
	@Column(length = 60) private String timezone;
	@Column(name = "allowed_ips", length = 500) private String allowedIps;
	@Column(nullable = false) private boolean enabled = true;
	@Column(name = "last_seen_at") private Instant lastSeenAt;
	@Column(name = "last_attlog_at") private Instant lastAttlogAt;
	protected ZkDevice() {}
	ZkDevice(UUID tenantId, String serialNumber, String name, UUID workSiteId, String directionMode, String timezone, String allowedIps) {
		this.tenantId = tenantId; this.serialNumber = serialNumber; this.name = name; this.workSiteId = workSiteId;
		this.directionMode = directionMode; this.timezone = blankToNull(timezone); this.allowedIps = blankToNull(allowedIps);
	}
	void update(String name, String directionMode, String timezone, String allowedIps, boolean enabled) {
		this.name = name; this.directionMode = directionMode; this.timezone = blankToNull(timezone);
		this.allowedIps = blankToNull(allowedIps); this.enabled = enabled;
	}
	void seen(boolean attlog) { lastSeenAt = Instant.now(); if (attlog) lastAttlogAt = lastSeenAt; }
	private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
	UUID getTenantId() { return tenantId; }
	String getSerialNumber() { return serialNumber; }
	String getName() { return name; }
	UUID getWorkSiteId() { return workSiteId; }
	String getDirectionMode() { return directionMode; }
	String getTimezone() { return timezone; }
	String getAllowedIps() { return allowedIps; }
	boolean isEnabled() { return enabled; }
	Instant getLastSeenAt() { return lastSeenAt; }
	Instant getLastAttlogAt() { return lastAttlogAt; }
}

@Entity
@Table(name = "integration_zk_pins")
class ZkPin extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(nullable = false, length = 40) private String pin;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	protected ZkPin() {}
	ZkPin(UUID tenantId, String pin, UUID employeeId) { this.tenantId = tenantId; this.pin = pin; this.employeeId = employeeId; }
	void rebind(UUID employeeId) { this.employeeId = employeeId; }
	String getPin() { return pin; }
	UUID getEmployeeId() { return employeeId; }
}

@Entity
@Table(name = "integration_zk_events")
class ZkEvent extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "device_id", nullable = false) private UUID deviceId;
	@Column(nullable = false, length = 40) private String pin;
	@Column(name = "occurred_at", nullable = false) private Instant occurredAt;
	@Column(name = "status_code", nullable = false) private int statusCode;
	@Column(name = "verify_mode", nullable = false) private int verifyMode;
	@Column(nullable = false, length = 500) private String raw;
	@Column(name = "employee_id") private UUID employeeId;
	@Column(name = "punch_id") private UUID punchId;
	@Column(nullable = false, length = 10) private String result;
	@Column(length = 300) private String detail;
	protected ZkEvent() {}
	ZkEvent(UUID tenantId, UUID deviceId, String pin, Instant occurredAt, int statusCode, int verifyMode, String raw) {
		this.tenantId = tenantId; this.deviceId = deviceId; this.pin = pin; this.occurredAt = occurredAt;
		this.statusCode = statusCode; this.verifyMode = verifyMode; this.raw = raw.length() > 500 ? raw.substring(0, 500) : raw;
	}
	void outcome(String result, UUID employeeId, UUID punchId, String detail) {
		this.result = result; this.employeeId = employeeId; this.punchId = punchId;
		this.detail = detail == null ? null : detail.substring(0, Math.min(300, detail.length()));
	}
	UUID getDeviceId() { return deviceId; }
	String getPin() { return pin; }
	Instant getOccurredAt() { return occurredAt; }
	int getStatusCode() { return statusCode; }
	int getVerifyMode() { return verifyMode; }
	UUID getEmployeeId() { return employeeId; }
	UUID getPunchId() { return punchId; }
	String getResult() { return result; }
	String getDetail() { return detail; }
}
