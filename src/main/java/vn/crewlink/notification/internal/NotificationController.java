package vn.crewlink.notification.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Chỉ thao tác trên thông báo của chính tài khoản đăng nhập; không nhận userId từ client. */
@RestController
@RequestMapping("/api/notifications/me")
@PreAuthorize("hasAuthority('NOTIFICATION_READ')")
class NotificationController {
	private final NotificationService service;
	NotificationController(NotificationService service) { this.service = service; }
	private static UUID me() {
		try { return UUID.fromString(SecurityContextHolder.getContext().getAuthentication().getName()); }
		catch (RuntimeException ex) { throw new AccessDeniedException("Cần đăng nhập"); }
	}
	@GetMapping
	List<NotificationView> list(@RequestParam(defaultValue = "false") boolean unreadOnly, @RequestParam(defaultValue = "30") int limit) {
		return service.list(me(), unreadOnly, limit);
	}
	@GetMapping("/unread-count")
	UnreadCount unread() { return new UnreadCount(service.unreadCount(me())); }
	@PostMapping("/{id}/read")
	NotificationView read(@PathVariable UUID id) { return service.markRead(me(), id); }
	@PostMapping("/read-all")
	UnreadCount readAll() { service.markAllRead(me()); return new UnreadCount(0); }
	@GetMapping("/preferences")
	PreferencesView preferences() { return service.preferences(me()); }
	@PutMapping("/preferences")
	PreferencesView updatePreferences(@RequestBody PreferencesRequest request) { return service.updatePreferences(me(), request); }
	@PostMapping("/devices")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void register(@Valid @RequestBody DeviceRequest request) { service.registerDevice(me(), request); }
	@DeleteMapping("/devices/{token}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void unregister(@PathVariable String token) { service.unregisterDevice(me(), token); }
}
