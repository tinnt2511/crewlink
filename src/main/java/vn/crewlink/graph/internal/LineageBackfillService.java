package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import vn.crewlink.attendance.AttendanceLineageQuery;
import vn.crewlink.payroll.PayrollGraphSnapshot;
import vn.crewlink.payroll.PayrollLineageQuery;

/**
 * Backfill đồ thị truy vết cho các kỳ lương đã khóa trước khi có tính năng truy vết (issue #92). Dùng đúng {@link LineageProjector#rebuildRun} nên cùng logic
 * và idempotent (MERGE) với lúc nhận {@code PayrollRunLocked}; chạy lại bao nhiêu lần cũng không nhân đôi nút/cạnh.
 * <p>
 * Không chặn luồng chạy lương: chỉ ĐỌC Postgres (kỳ khóa bất biến) và ghi Neo4j theo lô 100 nhân viên/transaction (xem projector), không giữ transaction Postgres
 * nào. Mỗi lần gọi xử lý tối đa {@code maxRuns} kỳ (cũ nhất trước) và báo còn lại bao nhiêu để người vận hành gọi tiếp; mỗi công ty chỉ chạy một backfill một lúc.
 * Chỉ dựng kỳ mà bảng công của tháng đã chốt (kỳ có dòng dùng bảng công nhưng tháng chưa chốt bị bỏ qua và báo cáo, không dựng nửa vời).
 * Sau khi dựng, đếm lại trong Neo4j các dòng chưa truy được đầy đủ (thiếu công thức hoặc thiếu bảng công) để rà soát.
 */
@Service
class LineageBackfillService {
	private static final Logger log = LoggerFactory.getLogger(LineageBackfillService.class);
	static final int DEFAULT_MAX_RUNS = 20;
	private static final String RUN_LINE_COUNTS = """
			MATCH (pl:PayslipLine {tenantId: $tenantId})-[:IN_RUN]->(r:PayrollRun) RETURN r.id AS run, count(pl) AS c
			""";
	/** Dòng của kỳ đã truy được đầy đủ: có công thức, và nếu dùng bảng công thì có cả bảng công. */
	private static final String TRACED = """
			MATCH (pl:PayslipLine {tenantId: $tenantId})-[:IN_RUN]->(:PayrollRun {tenantId: $tenantId, id: $runId})
			WHERE (pl)-[:USES_FORMULA]->() AND (NOT pl.id IN $attendanceLineIds OR (pl)-[:FROM_SNAPSHOT]->())
			RETURN count(pl) AS c
			""";

	/** Một kỳ đã xử lý: {@code untraceable} = dòng thiếu trong đồ thị hoặc thiếu công thức/bảng công sau khi dựng. */
	record RunResult(UUID runId, int year, int month, int lines, int untraceable, String outcome) {}
	record BackfillReport(UUID tenantId, int lockedRuns, int pendingBefore, int rebuiltRuns, int skippedRuns, int lines, int untraceableLines, int remainingRuns,
			List<RunResult> runs) {}
	record Progress(UUID tenantId, String state, int totalRuns, int doneRuns, UUID currentRunId, Instant startedAt, Instant finishedAt) {}

	private final PayrollGraphSnapshot snapshot;
	private final PayrollLineageQuery payroll;
	private final AttendanceLineageQuery attendance;
	private final LineageProjector lineage;
	private final Neo4jReader neo4j;
	private final Map<UUID, Progress> progress = new ConcurrentHashMap<>();
	private final Set<UUID> running = ConcurrentHashMap.newKeySet();
	LineageBackfillService(PayrollGraphSnapshot snapshot, PayrollLineageQuery payroll, AttendanceLineageQuery attendance, LineageProjector lineage, Neo4jReader neo4j) {
		this.snapshot = snapshot; this.payroll = payroll; this.attendance = attendance; this.lineage = lineage; this.neo4j = neo4j;
	}

	Progress progress(UUID tenantId) { return progress.get(tenantId); }

	BackfillReport backfill(UUID tenantId, int maxRuns) {
		if (!running.add(tenantId)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Backfill đồ thị truy vết của công ty này đang chạy");
		Instant started = Instant.now();
		try {
			Map<UUID, Integer> locked = snapshot.lockedRunLineCounts(tenantId);
			Map<UUID, Integer> inGraph = new HashMap<>();
			for (Record r : neo4j.read(RUN_LINE_COUNTS, Map.of("tenantId", tenantId.toString()))) inGraph.put(UUID.fromString(r.get("run").asString()), r.get("c").asInt());
			// Kỳ chưa đủ dòng trong đồ thị (chưa có node PayrollRun, hoặc dựng dở); kỳ cũ nhất trước nhờ thứ tự theo (năm, tháng).
			List<PayrollLineageQuery.RunLines> pending = new ArrayList<>();
			List<UUID> pendingIds = locked.entrySet().stream().filter(e -> inGraph.getOrDefault(e.getKey(), 0) < e.getValue()).map(Map.Entry::getKey).toList();
			for (UUID id : pendingIds) pending.add(payroll.lines(tenantId, id));
			pending.sort(java.util.Comparator.comparingInt(PayrollLineageQuery.RunLines::year).thenComparingInt(PayrollLineageQuery.RunLines::month));
			List<PayrollLineageQuery.RunLines> batch = pending.stream().limit(Math.max(1, maxRuns)).toList();
			progress.put(tenantId, new Progress(tenantId, "RUNNING", batch.size(), 0, null, started, null));
			List<RunResult> results = new ArrayList<>();
			int rebuilt = 0, skipped = 0, lines = 0, untraceable = 0;
			for (var run : batch) {
				progress.put(tenantId, new Progress(tenantId, "RUNNING", batch.size(), results.size(), run.runId(), started, null));
				RunResult result = process(tenantId, run);
				results.add(result);
				if ("REBUILT".equals(result.outcome())) { rebuilt++; lines += result.lines(); untraceable += result.untraceable(); } else skipped++;
				log.info("Backfill truy vết công ty {}: kỳ {}/{} ({}) {} — {}/{}", tenantId, run.month(), run.year(), run.runId(), result.outcome(), results.size(), batch.size());
			}
			progress.put(tenantId, new Progress(tenantId, "DONE", batch.size(), results.size(), null, started, Instant.now()));
			return new BackfillReport(tenantId, locked.size(), pending.size(), rebuilt, skipped, lines, untraceable, pending.size() - rebuilt, results);
		}
		catch (RuntimeException ex) {
			progress.put(tenantId, new Progress(tenantId, "FAILED", 0, 0, null, started, Instant.now()));
			throw ex;
		}
		finally { running.remove(tenantId); }
	}

	private RunResult process(UUID tenantId, PayrollLineageQuery.RunLines run) {
		List<UUID> attendanceEmployees = run.lines().stream().filter(PayrollLineageQuery.Line::usesAttendance).map(PayrollLineageQuery.Line::employeeId).distinct().toList();
		if (!attendanceEmployees.isEmpty() && attendance.month(tenantId, run.year(), run.month(), attendanceEmployees).isEmpty())
			return new RunResult(run.runId(), run.year(), run.month(), run.lines().size(), 0, "MONTH_NOT_CLOSED");
		lineage.rebuildRun(tenantId, run);
		List<String> attendanceLineIds = run.lines().stream().filter(PayrollLineageQuery.Line::usesAttendance).map(l -> l.lineId().toString()).collect(Collectors.toList());
		int traced = neo4j.read(TRACED, Map.of("tenantId", tenantId.toString(), "runId", run.runId().toString(), "attendanceLineIds", attendanceLineIds)).getFirst().get("c").asInt();
		return new RunResult(run.runId(), run.year(), run.month(), run.lines().size(), run.lines().size() - traced, "REBUILT");
	}
}
