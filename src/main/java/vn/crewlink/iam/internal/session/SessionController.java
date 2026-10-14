package vn.crewlink.iam.internal.session;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/me/session")
@Tag(name = "Session", description = "Ngữ cảnh phiên của người dùng hiện tại (quyền, role, settings) cho UI")
class SessionController {
	private final SessionService sessions;

	SessionController(SessionService sessions) { this.sessions = sessions; }

	@GetMapping
	@PreAuthorize("isAuthenticated()")
	@Operation(summary = "Lấy user, role, permission (kèm nhãn/module) và settings đã phân giải trong một lần gọi")
	SessionService.SessionView session(@RequestParam(value = "tenantId", required = false) UUID tenantId,
			@AuthenticationPrincipal Jwt jwt) {
		return sessions.session(UUID.fromString(jwt.getSubject()), tenantId)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Tài khoản không tồn tại"));
	}
}
