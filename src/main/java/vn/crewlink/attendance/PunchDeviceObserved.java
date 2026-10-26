package vn.crewlink.attendance;

import java.time.Instant;
import java.util.UUID;

/**
 * Lần chấm có định danh thiết bị, để module graph dựng đồ thị chống chấm hộ. Chỉ mang mã, không mang vị trí;
 * {@code wifiBssid} và {@code kioskId} có thể null (chỉ kênh WIFI/QR mới có).
 */
public record PunchDeviceObserved(UUID tenantId, UUID punchId, UUID employeeId, String deviceId, String source,
		String wifiBssid, UUID kioskId, Instant occurredAt) {}
