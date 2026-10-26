package vn.crewlink.graph.internal;

import java.time.Instant;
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
 * {@code (:Employee)-[:CO_PUNCH {count, firstTs, lastTs}]->(:Employee)}.
 * <p>
 * Mỗi lần chấm là một cạnh khóa theo {@code punchId} nên bản tin lặp lại vô hại (MERGE). {@code ts} là epoch millis để so sánh số học.
 * CO_PUNCH không cập nhật tăng dần theo event mà được dựng lại trọn bộ mỗi lần phân tích ({@link #replaceCoPunch}), nên không thể lệch số đếm.
 */
@Component
class FraudGraphWriter {
	private static final String LOCK = "MERGE (l:GraphLock {id: $lockId}) SET l.version = coalesce(l.version, 0) + 1";
	private static final String PUNCH = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (d:Device {tenantId: $tenantId, id: $deviceId})
			MERGE (e)-[p:PUNCHED {punchId: $punchId}]->(d)
			SET p.ts = $ts, p.method = $method
			""";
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
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			GraphKeys.adopt(tx, "Employee", employee, tenant);
			Map<String, Object> params = new HashMap<>();
			params.put("tenantId", tenant); params.put("employeeId", employee); params.put("deviceId", e.deviceId());
			params.put("punchId", e.punchId().toString()); params.put("ts", ts); params.put("method", e.source());
			tx.run(PUNCH, params);
			GraphKeys.touchEmployees(tx, tenant, List.of(employee), GraphKeys.nanos(Instant.now()));
			if (e.wifiBssid() != null) tx.run(WIFI, Map.of("tenantId", tenant, "deviceId", e.deviceId(), "bssid", e.wifiBssid(), "punchId", e.punchId().toString(), "ts", ts));
			if (e.kioskId() != null) tx.run(KIOSK, Map.of("tenantId", tenant, "employeeId", employee, "kioskId", e.kioskId().toString(), "punchId", e.punchId().toString(), "ts", ts));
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
	void prune(UUID tenantId, long before) {
		String tenant = tenantId.toString();
		write(tx -> {
			tx.run(LOCK, Map.of("lockId", "fraud:" + tenant));
			Map<String, Object> params = Map.of("tenantId", tenant, "before", before);
			tx.run(PRUNE_PUNCHED, params);
			tx.run(PRUNE_SEEN, params);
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
