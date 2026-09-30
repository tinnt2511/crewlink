package vn.crewlink.organization.internal.worksite;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Min;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;

public record UpdateWorkSiteRequest(
		@NotBlank String name,
		String address,
		@DecimalMin("-90") @DecimalMax("90") BigDecimal lat,
		@DecimalMin("-180") @DecimalMax("180") BigDecimal lng,
		@Min(1) Integer radiusM,
		@Pattern(regexp = "ACTIVE|INACTIVE") String status) {
}
