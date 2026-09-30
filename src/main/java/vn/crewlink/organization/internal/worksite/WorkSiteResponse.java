package vn.crewlink.organization.internal.worksite;

import java.math.BigDecimal;
import java.util.UUID;

public record WorkSiteResponse(
		UUID id,
		UUID tenantId,
		String name,
		String address,
		BigDecimal lat,
		BigDecimal lng,
		Integer radiusM,
		String status) {
}
