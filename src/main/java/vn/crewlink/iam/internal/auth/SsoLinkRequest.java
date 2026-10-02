package vn.crewlink.iam.internal.auth;

import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record SsoLinkRequest(@NotNull UUID userId,
		@NotBlank @Size(max = 500) String issuer,
		@NotBlank @Size(max = 255) String subject) {}
