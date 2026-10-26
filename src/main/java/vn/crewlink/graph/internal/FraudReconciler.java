package vn.crewlink.graph.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.AttendanceDeviceQuery;
import vn.crewlink.attendance.PunchDeviceObserved;

/**
 * Đối soát phần thiết bị/kiosk của MỘT công ty trong cửa sổ lưu giữ, gọi từ {@link GraphReconciliationService}: so tập mã lượt chấm
 * giữa Postgres (đã loại log bị hủy) và Neo4j, bổ sung lượt thiếu (event mất), gỡ lượt thừa (log bị hủy), rồi dựng lại cạnh gộp theo ngày.
 * Ngoài cửa sổ không đối soát vì cạnh từng lượt đã bị dọn có chủ đích. Cạnh SEEN_ON (Wifi) chỉ được sinh lại khi lượt chấm thiếu hẳn.
 */
@Component
class FraudReconciler {
	private static final Logger log = LoggerFactory.getLogger(FraudReconciler.class);
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final String NEO_KEYS = """
			MATCH (:Employee {tenantId: $tenantId})-[r:PUNCHED]->(:Device {tenantId: $tenantId}) WHERE r.ts >= $since RETURN 'P:' + r.punchId AS k
			UNION ALL
			MATCH (:Employee {tenantId: $tenantId})-[r:PUNCHED_AT]->(:Kiosk {tenantId: $tenantId}) WHERE r.ts >= $since RETURN 'K:' + r.punchId AS k
			""";
	private final AttendanceDeviceQuery attendance;
	private final Neo4jReader neo4j;
	private final FraudGraphWriter writer;
	private final int retentionDays;

	FraudReconciler(AttendanceDeviceQuery attendance, Neo4jReader neo4j, FraudGraphWriter writer, @Value("${crewlink.graph.fraud.retention-days:35}") int retentionDays) {
		this.attendance = attendance; this.neo4j = neo4j; this.writer = writer; this.retentionDays = retentionDays;
	}

	/** Trả về số khoá lệch trước khi sửa. */
	int reconcile(UUID tenantId) {
		Instant since = Instant.now().minus(Duration.ofDays(retentionDays));
		Map<String, PunchDeviceObserved> pg = new HashMap<>();
		for (PunchDeviceObserved p : attendance.since(tenantId, since)) {
			if (p.deviceId() != null) pg.put("P:" + p.punchId(), p);
			if (p.kioskId() != null) pg.put("K:" + p.punchId(), p);
		}
		Set<String> neo = new HashSet<>();
		for (Record r : neo4j.read(NEO_KEYS, Map.of("tenantId", tenantId.toString(), "since", since.toEpochMilli()))) neo.add(r.get("k").asString());

		Map<UUID, PunchDeviceObserved> missing = new HashMap<>();
		pg.forEach((k, p) -> { if (!neo.contains(k)) missing.put(p.punchId(), p); });
		List<String> extra = new ArrayList<>();
		for (String k : neo) if (!pg.containsKey(k)) extra.add(k.substring(2));
		int drift = missing.size() + extra.size();
		if (drift != 0) log.info("Đối soát thiết bị chấm công công ty {}: thiếu {} lượt, thừa {} lượt", tenantId, missing.size(), extra.size());
		missing.values().forEach(writer::record);
		writer.removePunches(tenantId, extra);
		// Luôn dựng lại cạnh gộp (rẻ, chỉ trong cửa sổ) để cũng vá được cạnh tạo trước khi có thuộc tính ngày.
		writer.rebuildAggregates(tenantId, since.atZone(ZONE).toLocalDate().toString());
		return drift;
	}
}
