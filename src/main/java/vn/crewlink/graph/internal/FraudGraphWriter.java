package vn.crewlink.graph.internal;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.neo4j.driver.exceptions.SessionExpiredException;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.PunchDeviceObserved;
import vn.crewlink.graph.GraphUnavailableException;

/**
 * Ghi đồ thị chống chấm hộ: {@code (:Employee)-[:PUNCHED {punchId, ts, method}]->(:Device)},
 * {@code (:Device)-[:SEEN_ON {punchId, ts}]->(:WifiBSSID)}, {@code (:Employee)-[:PUNCHED_AT {punchId, ts}]->(:Kiosk)} và cạnh dẫn xuất
 * {@code (:Employee)-[:CO_PUNCH {count, firstTs, lastTs}]->(:Employee)}, cộng cạnh gộp theo ngày
 * {@code (:Employee)-[:PUNCHED_AT {day, count, firstAt, lastAt}]->(:Device)} (một cạnh cho mỗi nhân viên × thiết bị × ngày).
 * Không có node cho từng lượt chấm; cạnh từng lượt chỉ để tìm cặp chấm cách nhau dưới 60 giây và bị dọn sau cửa sổ lưu giữ,
 * còn cạnh gộp nhỏ nên giữ lâu hơn.
 * <p>
 * Mỗi lần chấm là một cạnh khóa theo {@code punchId} nên bản tin lặp lại vô hại (MERGE). {@code ts} là epoch millis để so sánh số học.
 * Cạnh gộp luôn được TÍNH LẠI từ các cạnh từng lượt của đúng ngày đó (không cộng dồn), nên replay hay event đến muộn không làm lệch số đếm.
 * CO_PUNCH không cập nhật tăng dần theo event mà được dựng lại trọn bộ mỗi lần phân tích ({@link #replaceCoPunch}), nên không thể lệch số đếm.
 */
@Component
class FraudGraphWriter {
	private static final String LOCK = "MERGE (l:GraphLock {id: $lockId}) SET l.version = coalesce(l.version, 0) + 1";
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final String EMPLOYEE = "MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})";
	private static final String PUNCH = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (d:Device {tenantId: $tenantId, id: $deviceId})
			MERGE (e)-[p:PUNCHED {punchId: $punchId}]->(d)
			SET p.ts = $ts, p.method = $method, p.day = $day
			""";
	private static final String AGGREGATE = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})-[p:PUNCHED]->(d:Device {tenantId: $tenantId, id: $deviceId})
			WHERE p.day = $day
			WITH e, d, count(p) AS c, min(p.ts) AS firstAt, max(p.ts) AS lastAt
			MERGE (e)-[a:PUNCHED_AT {day: $day}]->(d)
			SET a.count = c, a.firstAt = firstAt, a.lastAt = lastAt
			""";
	/** Cạnh tạo trước khi có thuộc tính day (bản cũ): suy ra ngày theo giờ Việt Nam từ ts. */
	private static final String BACKFILL_DAY = """
			MATCH (:Employee {tenantId: $tenantId})-[p:PUNCHED]->(:Device {tenantId: $tenantId})
			WHERE p.day IS NULL
			SET p.day = toString(date(datetime({epochMillis: p.ts, timezone: 'Asia/Ho_Chi_Minh'})))
			""";
	private static final String DROP_AGGREGATES = "MATCH (:Employee {tenantId: $tenantId})-[a:PUNCHED_AT]->(:Device {tenantId: $tenantId}) WHERE a.day >= $fromDay DELETE a";
	private static final String REBUILD_AGGREGATES = """
			MATCH (e:Employee {tenantId: $tenantId})-[p:PUNCHED]->(d:Device {tenantId: $tenantId})
			WHERE p.day >= $fromDay
			WITH e, d, p.day AS day, count(p) AS c, min(p.ts) AS firstAt, max(p.ts) AS lastAt
			MERGE (e)-[a:PUNCHED_AT {day: day}]->(d)
			SET a.count = c, a.firstAt = firstAt, a.lastAt = lastAt
			""";
	private static final String DELETE_PUNCHED = "MATCH (:Employee {tenantId: $tenantId})-[r:PUNCHED]->(:Device) WHERE r.punchId IN $ids DELETE r";
	private static final String DELETE_SEEN = "MATCH (:Device {tenantId: $tenantId})-[r:SEEN_ON]->() WHERE r.punchId IN $ids DELETE r";
	private static final String DELETE_KIOSK = "MATCH (:Employee {tenantId: $tenantId})-[r:PUNCHED_AT]->(:Kiosk) WHERE r.punchId IN $ids DELETE r";
	private static final String PRUNE_AGGREGATES = "MATCH (:Employee {tenantId: $tenantId})-[a:PUNCHED_AT]->(:Device) WHERE a.day < $beforeDay DELETE a";
	private static final String WIFI = """
			MATCH (d:Device {tenantId: $tenantId, id: $deviceId})
			MERGE (w:WifiBSSID {tenantId: $tenantId, id: $bssid})
			MERGE (d)-[s:SEEN_ON {punchId: $punchId}]->(w)
			SET s.ts = $ts
			""";
	private static final String KIOSK = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (k:Kiosk {tenantId: $tenantId, id: $kioskId})
			MERGE (e)-[x:PUNCHED_AT {punchId: $punchId}]->(k)
			SET x.ts = $ts
			""";
	private static final String DROP_CO_PUNCH = "MATCH (:Employee {tenantId: $tenantId})-[r:CO_PUNCH]->(:Employee {tenantId: $tenantId}) DELETE r";
	private static final String CO_PUNCH = """
			UNWIND $pairs AS p
			MATCH (a:Employee {tenantId: $tenantId, id: p.a}), (b:Employee {tenantId: $tenantId, id: p.b})
			MERGE (a)-[r:CO_PUNCH]->(b)
			SET r.count = p.count, r.firstTs = p.firstTs, r.lastTs = p.lastTs
			""";
	private static final String PRUNE_PUNCHED = "MATCH (:Employee {tenantId: $tenantId})-[r:PUNCHED|PUNCHED_AT]->() WHERE r.ts < $before DELETE r";
	private static final String PRUNE_SEEN = "MATCH (:Device {tenantId: $tenantId})-[r:SEEN_ON]->() WHERE r.ts < $before DELETE r";
	private static final String PRUNE_NODES = "MATCH (n) WHERE (n:Device OR n:WifiBSSID OR n:Kiosk) AND n.tenantId = $tenantId AND NOT (n)--() DELETE n";

	private final Driver driver;
	FraudGraphWriter(Driver driver) { this.driver = driver; }

	void record(PunchDeviceObserved e) {
		write(tx -> {
			String tenant = e.tenantId().toString(), employee = e.employeeId().toString();
			long ts = e.occurredAt().toEpochMilli();
			String day = e.occurredAt().atZone(ZONE).toLocalDate().toString();
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			GraphKeys.adopt(tx, "Employee", employee, tenant);
			tx.run(EMPLOYEE, Map.of("tenantId", tenant, "employeeId", employee));
			GraphKeys.touchEmployees(tx, tenant, List.of(employee), GraphKeys.nanos(Instant.now()));
			if (e.deviceId() != null) {
				Map<String, Object> params = new HashMap<>();
				params.put("tenantId", tenant); params.put("employeeId", employee); params.put("deviceId", e.deviceId());
				params.put("punchId", e.punchId().toString()); params.put("ts", ts); params.put("method", e.source()); params.put("day", day);
				tx.run(PUNCH, params);
				tx.run(AGGREGATE, Map.of("tenantId", tenant, "employeeId", employee, "deviceId", e.deviceId(), "day", day));
				if (e.wifiBssid() != null) tx.run(WIFI, Map.of("tenantId", tenant, "deviceId", e.deviceId(), "bssid", e.wifiBssid(), "punchId", e.punchId().toString(), "ts", ts));
			}
			if (e.kioskId() != null) tx.run(KIOSK, Map.of("tenantId", tenant, "employeeId", employee, "kioskId", e.kioskId().toString(), "punchId", e.punchId().toString(), "ts", ts));
		});
	}

	/** Gỡ các cạnh từng lượt không còn trong Postgres (log bị hủy); cạnh gộp được dựng lại bởi {@link #rebuildAggregates}. */
	void removePunches(UUID tenantId, List<String> punchIds) {
		if (punchIds.isEmpty()) return;
		String tenant = tenantId.toString();
		write(tx -> {
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			Map<String, Object> params = Map.of("tenantId", tenant, "ids", punchIds);
			tx.run(DELETE_PUNCHED, params);
			tx.run(DELETE_SEEN, params);
			tx.run(DELETE_KIOSK, params);
			tx.run(PRUNE_NODES, Map.of("tenantId", tenant));
		});
	}

	/** Dựng lại cạnh gộp từ cạnh từng lượt cho các ngày từ {@code fromDay} (yyyy-MM-dd); cạnh cũ hơn mốc đó được giữ nguyên. */
	void rebuildAggregates(UUID tenantId, String fromDay) {
		String tenant = tenantId.toString();
		write(tx -> {
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			tx.run(BACKFILL_DAY, Map.of("tenantId", tenant));
			tx.run(DROP_AGGREGATES, Map.of("tenantId", tenant, "fromDay", fromDay));
			tx.run(REBUILD_AGGREGATES, Map.of("tenantId", tenant, "fromDay", fromDay));
		});
	}

	/** Dựng lại toàn bộ cạnh CO_PUNCH của công ty từ kết quả phân tích mới nhất. */
	void replaceCoPunch(UUID tenantId, List<FraudAnalyzer.Pair> pairs) {
		String tenant = tenantId.toString();
		List<Map<String, Object>> rows = new ArrayList<>();
		for (FraudAnalyzer.Pair p : pairs) rows.add(Map.of("a", p.a(), "b", p.b(), "count", p.count(), "firstTs", p.firstTs(), "lastTs", p.lastTs()));
		write(tx -> {
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			tx.run(DROP_CO_PUNCH, Map.of("tenantId", tenant));
			if (!rows.isEmpty()) tx.run(CO_PUNCH, Map.of("tenantId", tenant, "pairs", rows));
		});
	}

	/** Bỏ lần chấm cũ hơn {@code before} (epoch millis); Postgres vẫn giữ log gốc, đồ thị chỉ cần cửa sổ phân tích. */
	void prune(UUID tenantId, long before, String aggregateBeforeDay) {
		String tenant = tenantId.toString();
		write(tx -> {
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			Map<String, Object> params = Map.of("tenantId", tenant, "before", before);
			tx.run(PRUNE_PUNCHED, params);
			tx.run(PRUNE_SEEN, params);
			tx.run(PRUNE_AGGREGATES, Map.of("tenantId", tenant, "beforeDay", aggregateBeforeDay));
			tx.run(PRUNE_NODES, Map.of("tenantId", tenant));
		});
	}

	private void write(Consumer<TransactionContext> work) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(work::accept);
		}
		catch (ServiceUnavailableException | SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}
}
