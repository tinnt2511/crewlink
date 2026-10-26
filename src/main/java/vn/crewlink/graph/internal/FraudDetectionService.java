package vn.crewlink.graph.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import vn.crewlink.attendance.FraudSuspectSink;
import vn.crewlink.attendance.FraudSuspectSink.Suspect;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.graph.GraphUnavailableException;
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
			MATCH (e:Employee {tenantId: $tenantId})-[p:PUNCHED]->(d:Device {tenantId: $tenantId})
			WHERE p.ts >= $since AND p.ts <= $until
			WITH d, collect(DISTINCT e.id) AS ids, count(p) AS punches, min(p.ts) AS firstTs, max(p.ts) AS lastTs
			WHERE size(ids) > 1
			RETURN d.id AS device, ids, punches, firstTs, lastTs
			""";
	private static final String CO_PUNCHES = """
			MATCH (a:Employee {tenantId: $tenantId})-[p1:PUNCHED]->(d:Device {tenantId: $tenantId})<-[p2:PUNCHED]-(b:Employee {tenantId: $tenantId})
			WHERE a.id < b.id AND p1.ts >= $since AND p1.ts <= $until AND p2.ts >= $since AND p2.ts <= $until
			AND abs(p1.ts - p2.ts) < $gap
			RETURN a.id AS a, b.id AS b, d.id AS device, p1.ts AS tsA, p2.ts AS tsB, p1.punchId AS punchA, p2.punchId AS punchB
			""";

	private final Neo4jReader neo4j;
	private final FraudGraphWriter writer;
	private final FraudSuspectSink sink;
	private final OrganizationQuery organization;
	private final DataScopeService scopes;
	private final int windowDays, minPairCount, retentionDays, aggregateRetentionDays;

	FraudDetectionService(Neo4jReader neo4j, FraudGraphWriter writer, FraudSuspectSink sink, OrganizationQuery organization, DataScopeService scopes,
			@Value("${crewlink.graph.fraud.window-days:7}") int windowDays, @Value("${crewlink.graph.fraud.min-pair-count:3}") int minPairCount,
			@Value("${crewlink.graph.fraud.retention-days:35}") int retentionDays,
			@Value("${crewlink.graph.fraud.aggregate-retention-days:400}") int aggregateRetentionDays) {
		this.neo4j = neo4j; this.writer = writer; this.sink = sink; this.organization = organization; this.scopes = scopes;
		this.windowDays = windowDays; this.minPairCount = minPairCount; this.retentionDays = Math.max(retentionDays, windowDays); this.aggregateRetentionDays = Math.max(aggregateRetentionDays, this.retentionDays);
	}

	/** Mỗi đêm quét tuần tự từng công ty; lỗi của một công ty không chặn công ty khác, Neo4j sập thì dừng cả đêm. */
	@Scheduled(cron = "${crewlink.graph.fraud.cron:0 0 3 * * *}", zone = "Asia/Ho_Chi_Minh")
	void nightly() {
		for (UUID tenant : organization.tenantIds()) {
			try {
				Report report = detect(tenant, Instant.now());
				if (report.sharedDevices() + report.pairs() + report.clusters() > 0) log.info("Phát hiện chấm hộ công ty {}: {}", tenant, report);
			}
			catch (GraphUnavailableException ex) {
				log.warn("Dừng phát hiện chấm hộ vì Neo4j không khả dụng: {}", ex.getMessage());
				return;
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
		Map<String, Object> params = Map.of("tenantId", tenantId.toString(), "since", since, "until", until, "gap", CO_PUNCH_MILLIS);
		List<FraudAnalyzer.SharedDevice> shared = neo4j.read(SHARED, params).stream().map(FraudDetectionService::sharedDevice).toList();
		List<FraudAnalyzer.CoPunch> rows = neo4j.read(CO_PUNCHES, params).stream().map(FraudDetectionService::coPunch).toList();
		List<FraudAnalyzer.Pair> pairs = FraudAnalyzer.pairs(rows);
		List<FraudAnalyzer.Pair> suspectPairs = FraudAnalyzer.suspectPairs(pairs, minPairCount);
		List<FraudAnalyzer.Cluster> clusters = FraudAnalyzer.clusters(suspectPairs);

		Instant from = Instant.ofEpochMilli(since), to = Instant.ofEpochMilli(until);
		List<Suspect> suspects = new ArrayList<>();
		for (var d : shared) suspects.add(new Suspect(FraudSuspectSink.SHARED_DEVICE, "device:" + d.device(), uuids(d.employees()), d.risk(), from, to, sharedEvidence(d)));
		for (var p : suspectPairs) suspects.add(new Suspect(FraudSuspectSink.CO_PUNCH_PAIR, "pair:" + p.a() + ":" + p.b(), uuids(List.of(p.a(), p.b())), p.risk(), from, to, pairEvidence(p)));
		for (var c : clusters) suspects.add(new Suspect(FraudSuspectSink.CO_PUNCH_CLUSTER, "cluster:" + c.members().getFirst(), uuids(c.members()), c.risk(), from, to, clusterEvidence(c)));

		// Đồ thị dẫn xuất và dọn dữ liệu cũ chạy trước khi ghi Postgres: lỗi Neo4j thì chưa đổi gì bên Postgres.
		writer.replaceCoPunch(tenantId, pairs);
		writer.prune(tenantId, now.minus(Duration.ofDays(retentionDays)).toEpochMilli(),
				now.minus(Duration.ofDays(aggregateRetentionDays)).atZone(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate().toString());
		int created = sink.record(tenantId, suspects, now);
		return new Report(shared.size(), suspectPairs.size(), clusters.size(), pairs.size(), created);
	}

	record Report(int sharedDevices, int pairs, int clusters, int coPunchEdges, int newSuspects) {}

	private static FraudAnalyzer.SharedDevice sharedDevice(Record r) {
		return new FraudAnalyzer.SharedDevice(r.get("device").asString(), r.get("ids").asList(v -> v.asString()).stream().sorted().toList(),
				r.get("punches").asLong(), r.get("firstTs").asLong(), r.get("lastTs").asLong());
	}
	private static FraudAnalyzer.CoPunch coPunch(Record r) {
		return new FraudAnalyzer.CoPunch(r.get("a").asString(), r.get("b").asString(), r.get("device").asString(), r.get("tsA").asLong(), r.get("tsB").asLong(),
				r.get("punchA").asString(), r.get("punchB").asString());
	}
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
