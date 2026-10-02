package vn.crewlink.iam.internal.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
class AuthController {

	private final AuthService authService;
	private final MfaService mfaService;

	AuthController(AuthService authService, MfaService mfaService) {
		this.authService = authService;
		this.mfaService = mfaService;
	}

	@PostMapping("/login")
	ResponseEntity<Object> login(@Valid @RequestBody LoginRequest request) {
		Object result = authService.login(request);
		return ResponseEntity.status(result instanceof MfaChallengeResponse ? HttpStatus.ACCEPTED : HttpStatus.OK)
				.body(result);
	}

	@PostMapping("/2fa/setup")
	@PreAuthorize("isAuthenticated()")
	MfaSetupResponse setupMfa(@Valid @RequestBody MfaSetupRequest request) { return mfaService.setup(request); }

	@PostMapping("/2fa/confirm")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	void confirmMfa(@Valid @RequestBody MfaCodeRequest request) { mfaService.confirm(request); }

	@PostMapping("/2fa/verify")
	TokenPairResponse verifyMfa(@Valid @RequestBody MfaVerifyRequest request) {
		return authService.issueTokenPair(mfaService.verifyChallenge(request));
	}

	@PostMapping("/2fa/disable")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("isAuthenticated()")
	void disableMfa(@Valid @RequestBody MfaDisableRequest request) { mfaService.disable(request); }

	@org.springframework.web.bind.annotation.GetMapping("/2fa/status")
	@PreAuthorize("isAuthenticated()")
	java.util.Map<String, Boolean> mfaStatus() { return java.util.Map.of("enabled", mfaService.myStatus()); }

	@PostMapping("/refresh")
	TokenPairResponse refresh(@Valid @RequestBody RefreshRequest request) {
		return authService.refresh(request);
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void logout(@Valid @RequestBody RefreshRequest request) {
		authService.logout(request);
	}
}
