package vn.crewlink.organization;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Phát ra khi địa điểm làm việc / công trình (WorkSite) được tạo hoặc cập nhật.
 */
public record WorkSiteChanged(
		UUID workSiteId,
		UUID tenantId,
		String name,
		String address,
		BigDecimal lat,
		BigDecimal lng,
		Integer radiusM,
		String status,
		Instant occurredAt) {
}
