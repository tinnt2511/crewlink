package vn.crewlink.attendance.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SiteChannelController {
	private final SiteChannelService service;
	SiteChannelController(SiteChannelService service) { this.service = service; }

	@GetMapping("/api/attendance/tenants/{tenantId}/worksites/{siteId}/wifi")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	List<WifiView> wifi(@PathVariable UUID tenantId, @PathVariable UUID siteId) { return service.listWifi(tenantId, siteId); }
	@PostMapping("/api/attendance/tenants/{tenantId}/worksites/{siteId}/wifi")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	WifiView addWifi(@PathVariable UUID tenantId, @PathVariable UUID siteId, @Valid @RequestBody WifiRequest request) { return service.addWifi(tenantId, siteId, request); }
	@DeleteMapping("/api/attendance/tenants/{tenantId}/wifi/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	void removeWifi(@PathVariable UUID tenantId, @PathVariable UUID id) { service.removeWifi(tenantId, id); }

	@PostMapping("/api/attendance/tenants/{tenantId}/punches/wifi")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_PUNCH')")
	PunchView punchWifi(@PathVariable UUID tenantId, @Valid @RequestBody WifiPunchRequest request) { return service.punchByWifi(tenantId, request); }
	@PostMapping("/api/attendance/tenants/{tenantId}/punches/qr")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_PUNCH')")
	PunchView punchQr(@PathVariable UUID tenantId, @Valid @RequestBody QrPunchRequest request) { return service.punchByQr(tenantId, request); }

	@GetMapping("/api/attendance/tenants/{tenantId}/kiosks")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	List<KioskView> kiosks(@PathVariable UUID tenantId) { return service.listKiosks(tenantId); }
	/** Key chỉ trả về một lần ở đây; backend chỉ lưu bản băm. */
	@PostMapping("/api/attendance/tenants/{tenantId}/kiosks")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	KioskWithKey createKiosk(@PathVariable UUID tenantId, @Valid @RequestBody KioskRequest request) { return service.createKiosk(tenantId, request); }
	@PutMapping("/api/attendance/tenants/{tenantId}/kiosks/{id}")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	KioskView updateKiosk(@PathVariable UUID tenantId, @PathVariable UUID id, @Valid @RequestBody KioskUpdate request) { return service.updateKiosk(tenantId, id, request); }
	@PostMapping("/api/attendance/tenants/{tenantId}/kiosks/{id}/rotate-key")
	@PreAuthorize("hasAuthority('ATTENDANCE_CONFIGURE')")
	KioskWithKey rotate(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.rotateKiosk(tenantId, id); }

	/** Màn hình kiosk gọi lặp lại để lấy mã hiện tại; xác thực bằng key trong header, không dùng JWT. */
	@GetMapping("/api/kiosk/qr")
	ResponseEntity<KioskQr> kioskQr(@RequestHeader(name = "X-Kiosk-Key", required = false) String key) {
		return service.currentQr(key).map(qr -> ResponseEntity.ok().header("Cache-Control", "no-store").body(qr))
				.orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
	}
}
