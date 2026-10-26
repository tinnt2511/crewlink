package vn.crewlink.attendance;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cổng để job phân tích đồ thị đẩy nghi vấn gian lận về Postgres. Ghi idempotent theo
 * {@code (tenantId, kind, subjectKey)}: chạy lại cập nhật điểm/bằng chứng, không sinh bản sao và không mở lại nghi vấn HR đã xử lý.
 */
public interface FraudSuspectSink {
	String SHARED_DEVICE = "SHARED_DEVICE", CO_PUNCH_PAIR = "CO_PUNCH_PAIR", CO_PUNCH_CLUSTER = "CO_PUNCH_CLUSTER";

	/** @return số nghi vấn mới được tạo (không tính cập nhật). */
	int record(UUID tenantId, List<Suspect> suspects, Instant detectedAt);

	record Suspect(String kind, String subjectKey, List<UUID> employeeIds, double riskScore, Instant windowFrom, Instant windowTo,
			Map<String, Object> evidence) {}
}
