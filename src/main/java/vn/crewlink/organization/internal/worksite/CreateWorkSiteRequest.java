package vn.crewlink.organization.internal.worksite;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateWorkSiteRequest(
		@NotNull UUID tenantId,
		@NotBlank String name,
		String address,
		BigDecimal lat,
		BigDecimal lng,
		Integer radiusM) {
}
