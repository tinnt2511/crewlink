package vn.crewlink.iam.internal.auth;

import jakarta.validation.constraints.NotBlank;

record LoginRequest(@NotBlank String phone, @NotBlank String password) {
}
