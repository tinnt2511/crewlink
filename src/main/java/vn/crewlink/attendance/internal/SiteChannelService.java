package vn.crewlink.attendance.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePermissions;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.platform.BusinessConflictException;

/**
 * Kênh chấm công Wifi nội bộ và QR động (AT-03). Cả hai chỉ là bằng chứng "đang ở công trình": Wifi dựa trên BSSID do ứng dụng
 * khai báo, QR dựa trên mã đổi mỗi 30 giây hiển thị tại kiosk. Việc ghi log vẫn đi qua {@link PunchService}, nên luật điều động,
 * tháng đã chốt và idempotency giống GPS.
 */
@Service
class SiteChannelService {
	private static final Duration KIOSK_ONLINE_WITHIN = Duration.ofMinutes(5);
	private static final SecureRandom RANDOM = new SecureRandom();
	private final SiteWifiRepository wifi;
	private final KioskRepository kiosks;
	private final PunchService punches;
	private final AttendanceAccess access;
	private final OrganizationQuery organizations;
	private final AuditTrail audit;
	private final byte[] masterKey;
	SiteChannelService(SiteWifiRepository wifi, KioskRepository kiosks, PunchService punches, AttendanceAccess access,
			OrganizationQuery organizations, AuditTrail audit, @Value("${crewlink.attendance.qr-key:${crewlink.jwt.secret}}") String key) {
		this.wifi = wifi; this.kiosks = kiosks; this.punches = punches; this.access = access; this.organizations = organizations;
		this.audit = audit; this.masterKey = key.getBytes(StandardCharsets.UTF_8);
	}

	static String normalizeBssid(String bssid) { return bssid.trim().toLowerCase().replace('-', ':'); }
	private static String sha256(String value) {
		try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}
	private static String newKey() {
		byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
		return "kk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
	private void requireSite(UUID tenantId, UUID siteId) {
		if (!organizations.tenantOfWorkSite(siteId).equals(tenantId)) throw new NoSuchElementException("Không tìm thấy công trình trong công ty");
	}

	// ---- Wifi ----
	@Transactional
	WifiView addWifi(UUID tenantId, UUID siteId, WifiRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		requireSite(tenantId, siteId);
		String bssid = normalizeBssid(request.bssid());
		if (wifi.findByTenantIdAndBssid(tenantId, bssid).isPresent()) throw new BusinessConflictException("BSSID đã được đăng ký");
		SiteWifi saved = wifi.save(new SiteWifi(tenantId, siteId, bssid, request.ssid()));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SITE_WIFI, saved.getId(), AuditActions.CREATED, Set.of("workSiteId", "bssid", "ssid"));
		return new WifiView(saved.getId(), siteId, bssid, saved.getSsid());
	}
	@Transactional(readOnly = true)
	List<WifiView> listWifi(UUID tenantId, UUID siteId) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		requireSite(tenantId, siteId);
		return wifi.findByTenantIdAndWorkSiteIdOrderByBssid(tenantId, siteId).stream().map(w -> new WifiView(w.getId(), siteId, w.getBssid(), w.getSsid())).toList();
	}
	@Transactional
	void removeWifi(UUID tenantId, UUID id) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		SiteWifi w = wifi.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy Wifi"));
		wifi.delete(w);
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_SITE_WIFI, id, AuditActions.DELETED, Set.of("bssid"));
	}
	/** Công trình suy ra từ BSSID; BSSID lạ bị từ chối với cùng thông điệp để không dò được danh sách Wifi. */
	PunchView punchByWifi(UUID tenantId, WifiPunchRequest request) {
		SiteWifi site = wifi.findByTenantIdAndBssid(tenantId, normalizeBssid(request.bssid()))
				.orElseThrow(() -> new AccessDeniedException("Wifi hiện tại không phải Wifi chấm công của công ty"));
		return punches.selfService(tenantId, "WIFI", site.getWorkSiteId(), request.eventId(), request.direction(), request.deviceId(), normalizeBssid(request.bssid()), null);
	}

	// ---- Kiosk QR ----
	@Transactional
	KioskWithKey createKiosk(UUID tenantId, KioskRequest request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		requireSite(tenantId, request.workSiteId());
		String key = newKey();
		Kiosk saved = kiosks.save(new Kiosk(tenantId, request.workSiteId(), request.name().trim(), sha256(key)));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_KIOSK, saved.getId(), AuditActions.CREATED, Set.of("name", "workSiteId"));
		return new KioskWithKey(view(saved), key);
	}
	@Transactional(readOnly = true)
	List<KioskView> listKiosks(UUID tenantId) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		return kiosks.findByTenantIdOrderByName(tenantId).stream().map(this::view).toList();
	}
	@Transactional
	KioskView updateKiosk(UUID tenantId, UUID id, KioskUpdate request) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		Kiosk k = kiosks.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy kiosk"));
		k.update(request.name().trim(), request.enabled());
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_KIOSK, id, AuditActions.UPDATED, Set.of("name", "enabled"));
		return view(k);
	}
	@Transactional
	KioskWithKey rotateKiosk(UUID tenantId, UUID id) {
		access.requireCompany(AttendancePermissions.ATTENDANCE_CONFIGURE, tenantId);
		Kiosk k = kiosks.findByIdAndTenantId(id, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy kiosk"));
		String key = newKey();
		k.rotate(sha256(key));
		audit.record(tenantId, AuditEntityTypes.ATTENDANCE_KIOSK, id, AuditActions.KEY_ROTATED, Set.of("keyVersion"));
		return new KioskWithKey(view(k), key);
	}

	/** Kiosk tự xác thực bằng key (không có JWT); key sai hoặc kiosk bị tắt nhận 401 như nhau. */
	@Transactional
	Optional<KioskQr> currentQr(String key) {
		if (key == null || key.isBlank() || key.length() > 100) return Optional.empty();
		return kiosks.findByKeyHash(sha256(key.trim())).filter(Kiosk::isEnabled).map(k -> {
			k.seen();
			Instant now = Instant.now();
			return new KioskQr(QrToken.issue(masterKey, k.getId(), k.getKeyVersion(), QrToken.windowOf(now)),
					(int) QrToken.secondsLeft(now), QrToken.WINDOW_SECONDS, k.getName());
		});
	}

	PunchView punchByQr(UUID tenantId, QrPunchRequest request) {
		QrToken.Parsed parsed = QrToken.parse(request.token());
		Kiosk kiosk = kiosks.findById(parsed.kioskId()).filter(k -> k.getTenantId().equals(tenantId) && k.isEnabled())
				.orElseThrow(() -> new AccessDeniedException("Mã QR không hợp lệ hoặc đã hết hạn"));
		if (!QrToken.valid(masterKey, parsed, kiosk.getKeyVersion(), Instant.now()))
			throw new AccessDeniedException("Mã QR không hợp lệ hoặc đã hết hạn");
		return punches.selfService(tenantId, "QR", kiosk.getWorkSiteId(), request.eventId(), request.direction(), request.deviceId(), null, kiosk.getId());
	}

	private KioskView view(Kiosk k) {
		return new KioskView(k.getId(), k.getWorkSiteId(), k.getName(), k.isEnabled(), k.getKeyVersion(),
				k.getLastSeenAt() != null && k.getLastSeenAt().isAfter(Instant.now().minus(KIOSK_ONLINE_WITHIN)), k.getLastSeenAt());
	}
}
