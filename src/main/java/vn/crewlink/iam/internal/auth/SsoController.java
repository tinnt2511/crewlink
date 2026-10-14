package vn.crewlink.iam.internal.auth;

import java.util.Map;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.iam.IamPermissions.IAM_SSO_LINK;

@RestController
@RequestMapping("/api/auth/sso")
class SsoController {
	private final SsoService service;
	private final AuthService auth;
	private final boolean enabled;
	SsoController(SsoService service, AuthService auth,
			@Value("${spring.security.oauth2.client.registration.crewlink.client-id:}") String clientId) {
		this.service = service; this.auth = auth; this.enabled = !clientId.isBlank();
	}
	@GetMapping("/config")
	Map<String, Object> config() { return Map.of("enabled", enabled, "authorizationUrl", "/oauth2/authorization/crewlink"); }
	@PostMapping("/links")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + IAM_SSO_LINK + "')")
	SsoLinkResponse link(@Valid @RequestBody SsoLinkRequest request) { return service.link(request); }
	@PostMapping("/exchange")
	ResponseEntity<Object> exchange(@Valid @RequestBody SsoExchangeRequest request) {
		Object result = auth.completePrimaryAuthentication(service.exchange(request));
		return ResponseEntity.status(result instanceof MfaChallengeResponse ? HttpStatus.ACCEPTED : HttpStatus.OK)
				.body(result);
	}
}
