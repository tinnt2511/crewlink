package vn.crewlink.attendance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Adapter bên ngoài đã xác thực nguồn mới được gọi API này. */
public interface AttendanceIngest {
	UUID ingest(ExternalPunch punch);
	record ExternalPunch(UUID tenantId, UUID employeeId, UUID workSiteId, String source,
			String direction, String externalEventId, Instant occurredAt,
			BigDecimal latitude, BigDecimal longitude, String deviceId, String wifiBssid, UUID kioskId) {
		/** Nguồn không có định danh thiết bị (máy chấm công, Excel, web cũ). */
		public ExternalPunch(UUID tenantId, UUID employeeId, UUID workSiteId, String source, String direction,
				String externalEventId, Instant occurredAt, BigDecimal latitude, BigDecimal longitude) {
			this(tenantId, employeeId, workSiteId, source, direction, externalEventId, occurredAt, latitude, longitude, null, null, null);
		}
	}
}
