package vn.crewlink.organization.internal.tenant;

import jakarta.validation.constraints.Size;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;

public record CreateTenantRequest(
		@NotBlank String code,
		@NotBlank String name,
		@Size(max = 30) String taxCode,
		@Size(max = 500) String address,
		@Size(max = 255) String legalRepresentative) {
}
