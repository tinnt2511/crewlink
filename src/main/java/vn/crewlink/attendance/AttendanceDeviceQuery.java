package vn.crewlink.attendance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Cổng đọc cho module graph đối soát đồ thị chống chấm hộ với Postgres: chỉ log có thiết bị/kiosk, đã loại log bị hủy, không có vị trí. */
public interface AttendanceDeviceQuery {
	List<PunchDeviceObserved> since(UUID tenantId, Instant since);
}
