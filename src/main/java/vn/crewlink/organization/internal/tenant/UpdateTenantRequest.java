package vn.crewlink.organization.internal.tenant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record UpdateTenantRequest(@NotBlank @Size(max = 255) String name,
		@Size(max = 30) String taxCode,
		@Size(max = 500) String address,
		@Size(max = 255) String legalRepresentative) {}
