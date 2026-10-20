package vn.crewlink.notification.internal;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
import org.springframework.web.server.ResponseStatusException;

import vn.crewlink.platform.NotificationService;

@RestController
@RequestMapping("/api/notifications")
class NotificationController {

	private final NotificationInbox inbox;
	private final NotificationService notifications;
	private final FirebaseProperties firebase;

	NotificationController(NotificationInbox inbox, NotificationService notifications, FirebaseProperties firebase) {
		this.inbox = inbox;
		this.notifications = notifications;
		this.firebase = firebase;
	}

	/** Cấu hình Firebase cho trình duyệt (không bí mật). enabled = false thì web không đăng ký thông báo đẩy. */
	record PushConfig(boolean enabled, FirebaseProperties.Web web) {}

	@GetMapping("/push-config")
	PushConfig pushConfig() {
		FirebaseProperties.Web web = firebase.web();
		return firebase.enabled() && web != null && web.complete() ? new PushConfig(true, web) : new PushConfig(false, null);
	}

	@GetMapping("/me")
	NotificationPage list(@RequestParam UUID tenantId,
			@RequestParam(defaultValue = "ALL") String status,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "10") int size,
			@AuthenticationPrincipal Jwt jwt) {
		return inbox.list(tenantId, userId(jwt), InboxStatus.from(status), page, size);
	}

	@GetMapping("/me/unread-count")
	UnreadCount unread(@RequestParam UUID tenantId, @AuthenticationPrincipal Jwt jwt) {
		return new UnreadCount(inbox.unreadCount(tenantId, userId(jwt)));
	}

	@PostMapping("/me/{historyId}/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void read(@PathVariable UUID historyId, @RequestParam UUID tenantId, @AuthenticationPrincipal Jwt jwt) {
		notifications.markRead(tenantId, userId(jwt), historyId);
	}

	@PostMapping("/me/read-all")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void readAll(@RequestParam UUID tenantId, @AuthenticationPrincipal Jwt jwt) {
		notifications.markAllRead(tenantId, userId(jwt));
	}

	@GetMapping("/me/preferences")
	NotificationPreferenceView preference(@RequestParam UUID tenantId, @AuthenticationPrincipal Jwt jwt) {
		return inbox.preference(tenantId, userId(jwt));
	}

	@PutMapping("/me/preferences")
	NotificationPreferenceView savePreference(@RequestParam UUID tenantId, @RequestBody PreferenceRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		if (request.inAppEnabled() == null || request.mailEnabled() == null || request.pushEnabled() == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cần đủ ba cờ kênh");
		}
		return inbox.savePreference(tenantId, userId(jwt), request.inAppEnabled(), request.mailEnabled(), request.pushEnabled());
	}

	@PostMapping("/me/push-tokens")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void registerToken(@RequestBody PushTokenRequest request, @AuthenticationPrincipal Jwt jwt) {
		if (request.token() == null || request.token().isBlank()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Thiếu token");
		}
		inbox.registerToken(userId(jwt), request.token(), request.userAgent());
	}

	@DeleteMapping("/me/push-tokens")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void deleteToken(@RequestParam String token, @AuthenticationPrincipal Jwt jwt) {
		userId(jwt);
		inbox.deleteToken(token);
	}

	private UUID userId(Jwt jwt) {
		return UUID.fromString(jwt.getSubject());
	}
}
