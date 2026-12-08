package vn.crewlink.graph.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.crewlink.attendance.FraudSuspectSink;
import vn.crewlink.attendance.FraudSuspectSink.Suspect;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.organization.OrganizationQuery;

/**
 * Phát hiện chấm hộ/dùng chung điện thoại bằng đồ thị, chạy hằng đêm và đẩy kết quả về Postgres thành nghi vấn
 * ({@link FraudSuspectSink}) để HR xử lý. Ba loại tín hiệu trong cửa sổ {@code windowDays} (mặc định 7 ngày):
 * <ul>
 * <li>{@code SHARED_DEVICE}: một thiết bị gắn với hơn một nhân viên.</li>
 * <li>{@code CO_PUNCH_PAIR}: cặp nhân viên chấm cùng thiết bị cách nhau dưới 60 giây từ {@code minPairCount} lần trở lên.</li>
 * <li>{@code CO_PUNCH_CLUSTER}: cụm liên thông (từ 3 người) trên đồ thị CO_PUNCH của các cặp đạt ngưỡng; điểm = kích thước cụm × tần suất.</li>
 * </ul>
 * Mỗi nghi vấn mang bằng chứng (thiết bị, thời điểm, số lần). Đây là tín hiệu để hỏi lại, không phải kết luận gian lận.
 */
@Service
class FraudDetectionService {
	private static final Logger log = LoggerFactory.getLogger(FraudDetectionService.class);
	static final long CO_PUNCH_MILLIS = 60_000;

	private static final String SHARED = """
			SELECT p.device_id, array_agg(DISTINCT p.employee_id::text) AS ids, count(*) AS punches,
			       (min(EXTRACT(EPOCH FROM p.occurred_at)) * 1000)::bigint AS first_ts, (max(EXTRACT(EPOCH FROM p.occurred_at)) * 1000)::bigint AS last_ts
			  FROM attendance_punches p
			 WHERE p.tenant_id = :tenantId AND p.device_id IS NOT NULL AND p.occurred_at >= :since AND p.occurred_at <= :until
			   AND NOT EXISTS (SELECT 1 FROM attendance_punch_voids v WHERE v.punch_id = p.id)
			 GROUP BY p.device_id HAVING count(DISTINCT p.employee_id) > 1
			""";
	private static final String CO_PUNCHES = """
			SELECT a.employee_id AS a, b.employee_id AS b, a.device_id AS device,
			       (EXTRACT(EPOCH FROM a.occurred_at) * 1000)::bigint AS ts_a, (EXTRACT(EPOCH FROM b.occurred_at) * 1000)::bigint AS ts_b,
			       a.id AS punch_a, b.id AS punch_b
			  FROM attendance_punches a JOIN attendance_punches b ON b.tenant_id = a.tenant_id AND b.device_id = a.device_id AND a.employee_id < b.employee_id
			 WHERE a.tenant_id = :tenantId AND a.device_id IS NOT NULL
			   AND a.occurred_at >= :since AND a.occurred_at <= :until AND b.occurred_at >= :since AND b.occurred_at <= :until
			   AND abs(EXTRACT(EPOCH FROM (a.occurred_at - b.occurred_at)) * 1000) < :gap
			   AND NOT EXISTS (SELECT 1 FROM attendance_punch_voids v WHERE v.punch_id = a.id)
			   AND NOT EXISTS (SELECT 1 FROM attendance_punch_voids v WHERE v.punch_id = b.id)
			""";

	private final JdbcClient jdbc;
	private final FraudSuspectSink sink;
	private final OrganizationQuery organization;
	private final DataScopeService scopes;
	private final int windowDays, minPairCount;

	FraudDetectionService(JdbcClient jdbc, FraudSuspectSink sink, OrganizationQuery organization, DataScopeService scopes,
			@Value("${crewlink.graph.fraud.window-days:7}") int windowDays, @Value("${crewlink.graph.fraud.min-pair-count:3}") int minPairCount) {
		this.jdbc = jdbc; this.sink = sink; this.organization = organization; this.scopes = scopes;
		this.windowDays = windowDays; this.minPairCount = minPairCount;
	}

	/** Mỗi đêm quét tuần tự từng công ty; lỗi của một công ty không chặn công ty khác. */
	@Scheduled(cron = "${crewlink.graph.fraud.cron:0 0 3 * * *}", zone = "Asia/Ho_Chi_Minh")
	void nightly() {
		for (UUID tenant : organization.tenantIds()) {
			try {
				Report report = detect(tenant, Instant.now());
				if (report.sharedDevices() + report.pairs() + report.clusters() > 0) log.info("Phát hiện chấm hộ công ty {}: {}", tenant, report);
			}
			catch (RuntimeException ex) {
				log.error("Phát hiện chấm hộ công ty {} lỗi (bỏ qua, tiếp tục công ty khác)", tenant, ex);
			}
		}
	}

	/** Chạy tay ngoài lịch đêm (ADMIN/HR, phạm vi công ty). */
	Report run(UUID tenantId) {
		scopes.requireCompany(GraphPermissions.GRAPH_FRAUD_DETECT, tenantId);
		return detect(tenantId, Instant.now());
	}

	Report detect(UUID tenantId, Instant now) {
		long until = now.toEpochMilli(), since = now.minus(Duration.ofDays(windowDays)).toEpochMilli();
		java.sql.Timestamp sinceTs = java.sql.Timestamp.from(Instant.ofEpochMilli(since)), untilTs = java.sql.Timestamp.from(now);
		List<FraudAnalyzer.SharedDevice> shared = jdbc.sql(SHARED).param("tenantId", tenantId).param("since", sinceTs).param("until", untilTs)
				.query((rs, i) -> new FraudAnalyzer.SharedDevice(rs.getString("device_id"), java.util.Arrays.stream((String[]) rs.getArray("ids").getArray()).sorted().toList(),
						rs.getLong("punches"), rs.getLong("first_ts"), rs.getLong("last_ts"))).list();
		List<FraudAnalyzer.CoPunch> rows = jdbc.sql(CO_PUNCHES).param("tenantId", tenantId).param("since", sinceTs).param("until", untilTs).param("gap", (double) CO_PUNCH_MILLIS)
				.query((rs, i) -> new FraudAnalyzer.CoPunch(rs.getString("a"), rs.getString("b"), rs.getString("device"), rs.getLong("ts_a"), rs.getLong("ts_b"),
						rs.getString("punch_a"), rs.getString("punch_b"))).list();
		List<FraudAnalyzer.Pair> pairs = FraudAnalyzer.pairs(rows);
		List<FraudAnalyzer.Pair> suspectPairs = FraudAnalyzer.suspectPairs(pairs, minPairCount);
		List<FraudAnalyzer.Cluster> clusters = FraudAnalyzer.clusters(suspectPairs);

		Instant from = Instant.ofEpochMilli(since), to = Instant.ofEpochMilli(until);
		List<Suspect> suspects = new ArrayList<>();
		for (var d : shared) suspects.add(new Suspect(FraudSuspectSink.SHARED_DEVICE, "device:" + d.device(), uuids(d.employees()), d.risk(), from, to, sharedEvidence(d)));
		for (var p : suspectPairs) suspects.add(new Suspect(FraudSuspectSink.CO_PUNCH_PAIR, "pair:" + p.a() + ":" + p.b(), uuids(List.of(p.a(), p.b())), p.risk(), from, to, pairEvidence(p)));
		for (var c : clusters) suspects.add(new Suspect(FraudSuspectSink.CO_PUNCH_CLUSTER, "cluster:" + c.members().getFirst(), uuids(c.members()), c.risk(), from, to, clusterEvidence(c)));

		int created = sink.record(tenantId, suspects, now);
		return new Report(shared.size(), suspectPairs.size(), clusters.size(), pairs.size(), created);
	}

	record Report(int sharedDevices, int pairs, int clusters, int coPunchEdges, int newSuspects) {}

	private static List<UUID> uuids(List<String> ids) { return ids.stream().map(UUID::fromString).toList(); }

	private static Map<String, Object> sharedEvidence(FraudAnalyzer.SharedDevice d) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("rule", "Thiết bị gắn với hơn một nhân viên trong cửa sổ phân tích");
		m.put("device", d.device()); m.put("employees", d.employees()); m.put("punches", d.punches()); m.put("firstTs", d.firstTs()); m.put("lastTs", d.lastTs());
		return m;
	}
	private static Map<String, Object> pairEvidence(FraudAnalyzer.Pair p) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("rule", "Hai nhân viên chấm cùng thiết bị cách nhau dưới " + CO_PUNCH_MILLIS / 1000 + " giây");
		m.put("employees", List.of(p.a(), p.b())); m.put("count", p.count()); m.put("devices", List.copyOf(p.devices()));
		m.put("firstTs", p.firstTs()); m.put("lastTs", p.lastTs()); m.put("samples", p.samples().stream().map(FraudAnalyzer::sample).toList());
		return m;
	}
	private static Map<String, Object> clusterEvidence(FraudAnalyzer.Cluster c) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("rule", "Cụm nhân viên liên thông qua các cặp đồng chấm");
		m.put("members", c.members()); m.put("coPunches", c.coPunches());
		m.put("pairs", c.pairs().stream().map(p -> Map.of("a", p.a(), "b", p.b(), "count", p.count(), "devices", List.copyOf(p.devices()))).toList());
		return m;
	}
}
