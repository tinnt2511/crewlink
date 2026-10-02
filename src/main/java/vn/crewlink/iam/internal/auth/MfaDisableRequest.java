package vn.crewlink.iam.internal.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

record MfaDisableRequest(@NotBlank String password,
		@NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}
