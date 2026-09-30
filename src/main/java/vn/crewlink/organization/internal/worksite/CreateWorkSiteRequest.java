package vn.crewlink.organization.internal.worksite;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Min;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record CreateWorkSiteRequest(
		@NotNull UUID tenantId,
		@NotBlank String name,
		String address,
		@DecimalMin("-90") @DecimalMax("90") BigDecimal lat,
		@DecimalMin("-180") @DecimalMax("180") BigDecimal lng,
		@Min(1) Integer radiusM) {
}
