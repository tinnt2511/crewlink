package vn.crewlink.organization.internal.worksite;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;

public record UpdateWorkSiteRequest(
		@NotBlank String name,
		String address,
		BigDecimal lat,
		BigDecimal lng,
		Integer radiusM,
		String status) {
}
