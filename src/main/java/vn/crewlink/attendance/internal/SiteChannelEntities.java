package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "attendance_site_wifi")
class SiteWifi extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "work_site_id", nullable = false) private UUID workSiteId;
	@Column(nullable = false, length = 17) private String bssid;
	@Column(length = 64) private String ssid;
	protected SiteWifi() {}
	SiteWifi(UUID tenantId, UUID workSiteId, String bssid, String ssid) {
		this.tenantId = tenantId; this.workSiteId = workSiteId; this.bssid = bssid; this.ssid = ssid == null || ssid.isBlank() ? null : ssid.trim();
	}
	UUID getTenantId() { return tenantId; }
	UUID getWorkSiteId() { return workSiteId; }
	String getBssid() { return bssid; }
	String getSsid() { return ssid; }
}

@Entity
@Table(name = "attendance_kiosks")
class Kiosk extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "work_site_id", nullable = false) private UUID workSiteId;
	@Column(nullable = false) private String name;
	@Column(name = "key_hash", nullable = false, length = 64) private String keyHash;
	@Column(name = "key_version", nullable = false) private int keyVersion = 1;
	@Column(nullable = false) private boolean enabled = true;
	@Column(name = "last_seen_at") private Instant lastSeenAt;
	protected Kiosk() {}
	Kiosk(UUID tenantId, UUID workSiteId, String name, String keyHash) {
		this.tenantId = tenantId; this.workSiteId = workSiteId; this.name = name; this.keyHash = keyHash;
	}
	void update(String name, boolean enabled) { this.name = name; this.enabled = enabled; }
	/** Cấp key mới và tăng version: key cũ và mọi mã QR đã phát đều hết hiệu lực. */
	void rotate(String newKeyHash) { keyHash = newKeyHash; keyVersion++; }
	void seen() { lastSeenAt = Instant.now(); }
	UUID getTenantId() { return tenantId; }
	UUID getWorkSiteId() { return workSiteId; }
	String getName() { return name; }
	int getKeyVersion() { return keyVersion; }
	boolean isEnabled() { return enabled; }
	Instant getLastSeenAt() { return lastSeenAt; }
}
