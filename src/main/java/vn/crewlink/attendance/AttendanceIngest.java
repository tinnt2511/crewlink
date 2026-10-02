package vn.crewlink.attendance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Adapter bên ngoài đã xác thực nguồn mới được gọi API này. */
public interface AttendanceIngest {
	UUID ingest(ExternalPunch punch);
	record ExternalPunch(UUID tenantId, UUID employeeId, UUID workSiteId, String source,
			String direction, String externalEventId, Instant occurredAt,
			BigDecimal latitude, BigDecimal longitude) {}
}
