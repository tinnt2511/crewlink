package vn.crewlink.organization.internal.tenant;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;

public record CreateTenantRequest(
		@NotBlank String code,
		@NotBlank String name) {
}
