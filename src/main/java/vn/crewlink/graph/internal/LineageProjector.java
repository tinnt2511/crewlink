package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.AttendanceLineageQuery;
import vn.crewlink.payroll.PayrollLineageQuery;
import vn.crewlink.payroll.PayrollRunLocked;

/**
 * Dựng đồ thị truy vết của một kỳ lương ngay khi kỳ bị khóa (kỳ khóa và bảng công đã chốt đều bất biến nên ghi một lần, MERGE nên replay an toàn):
 * {@code (:PayslipLine)-[:IN_RUN]->(:PayrollRun)}, {@code -[:USES_FORMULA]->(:FormulaVersion)}, {@code -[:USES_INPUT {variable}]->(:SalaryRecord|:LegalParameter)}, {@code -[:FROM_SNAPSHOT]->(:TimesheetSnapshot)-[:AGGREGATES]->(:DailyAttendance)
 * -[:DERIVED_FROM]->(:PunchLog|:Request|:Roster)} và {@code (:Adjustment)-[:CORRECTS]->(:DailyAttendance)}, {@code -[:SETTLED_IN]->(:PayrollRun)}.
 * <p>
 * Chỉ lưu khóa tham chiếu và nhãn (mã, ngày, loại); KHÔNG lưu số tiền, giá trị đầu vào hay số phút công. Khối lượng: node log/đơn chỉ được tạo cho tháng
 * của kỳ đã khóa (không phải mọi log), và ghi theo lô nhân viên để không giữ cả kỳ trong một transaction.
 * {@code FROM_SNAPSHOT} chỉ nối dòng có dùng biến bảng công; {@code SETTLED_IN} suy ra từ quy tắc "điều chỉnh của tháng đã chốt được quyết toán ở kỳ
 * lương khóa của tháng đó" (hệ thống không cho điều chỉnh sau khi chốt công).
 */
@Component
class LineageProjector {
	private static final int CHUNK = 100;
	/**
	 * Dòng lương và phiên bản công thức được chiếu bởi hai transaction độc lập; không tuần tự hóa thì mỗi bên không thấy dữ liệu chưa commit của bên kia và
	 * cùng bỏ lỡ cạnh USES_FORMULA. Cùng khóa theo tenant với {@code PayrollProjector} (khóa ghi giữ đến khi commit).
	 */
	private static final String TENANT_LOCK = """
			MERGE (g:GraphLock {id: $tenantId})
			SET g.version = coalesce(g.version, 0) + 1
			""";
	private static final String LINES = """
			MERGE (r:PayrollRun {tenantId: $tenantId, id: $runId}) SET r.year = $year, r.month = $month
			WITH r UNWIND $lines AS l
			MERGE (pl:PayslipLine {tenantId: $tenantId, id: l.id})
			SET pl.employeeId = l.employeeId, pl.componentCode = l.code, pl.formulaVersion = l.version
			MERGE (pl)-[:IN_RUN]->(r)
			WITH pl, l
			OPTIONAL MATCH (v:FormulaVersion {tenantId: $tenantId, version: l.version})-[:OF]->(:PayComponent {tenantId: $tenantId, code: l.code})
			FOREACH (x IN CASE WHEN v IS NULL THEN [] ELSE [1] END | MERGE (pl)-[:USES_FORMULA]->(v))
			""";
	// Nút hồ sơ lương / tham số pháp lý chỉ mang khóa và ngày hiệu lực (+ mã tham số), không có số tiền hay tỷ lệ; cạnh mang tên biến công thức đã dùng.
	private static final String SALARY_INPUTS = """
			UNWIND $items AS i
			MATCH (pl:PayslipLine {tenantId: $tenantId, id: i.lineId})
			MERGE (n:SalaryRecord {tenantId: $tenantId, id: i.id}) SET n.effectiveFrom = i.effectiveFrom
			MERGE (pl)-[u:USES_INPUT {variable: i.variable}]->(n) SET u.origin = i.origin
			""";
	private static final String LEGAL_INPUTS = """
			UNWIND $items AS i
			MATCH (pl:PayslipLine {tenantId: $tenantId, id: i.lineId})
			MERGE (n:LegalParameter {tenantId: $tenantId, id: i.id}) SET n.code = i.code, n.effectiveFrom = i.effectiveFrom
			MERGE (pl)-[u:USES_INPUT {variable: i.variable}]->(n) SET u.origin = i.origin
			""";
	private static final String SNAPSHOTS = """
			UNWIND $snapshots AS s
			MERGE (n:TimesheetSnapshot {tenantId: $tenantId, id: s.id}) SET n.employeeId = s.employeeId, n.year = $year, n.month = $month
			WITH n, s UNWIND s.lineIds AS lineId
			MATCH (pl:PayslipLine {tenantId: $tenantId, id: lineId})
			MERGE (pl)-[:FROM_SNAPSHOT]->(n)
			""";
	private static final String DAYS = """
			UNWIND $days AS d
			MATCH (s:TimesheetSnapshot {tenantId: $tenantId, id: d.snapshotId})
			MERGE (x:DailyAttendance {tenantId: $tenantId, id: d.id}) SET x.employeeId = d.employeeId, x.workDate = d.date, x.origin = d.origin
			MERGE (s)-[:AGGREGATES]->(x)
			""";
	private static final String PUNCHES = """
			UNWIND $items AS i
			MATCH (d:DailyAttendance {tenantId: $tenantId, id: i.dailyId})
			MERGE (n:PunchLog {tenantId: $tenantId, id: i.id}) SET n.direction = i.direction, n.source = i.source, n.occurredAt = i.at
			MERGE (d)-[:DERIVED_FROM]->(n)
			""";
	private static final String REQUESTS = """
			UNWIND $items AS i
			MATCH (d:DailyAttendance {tenantId: $tenantId, id: i.dailyId})
			MERGE (n:Request {tenantId: $tenantId, id: i.id}) SET n.kind = i.detail
			MERGE (d)-[:DERIVED_FROM]->(n)
			""";
	private static final String ROSTERS = """
			UNWIND $items AS i
			MATCH (d:DailyAttendance {tenantId: $tenantId, id: i.dailyId})
			MERGE (n:Roster {tenantId: $tenantId, id: i.id}) SET n.workDate = i.date
			MERGE (d)-[:DERIVED_FROM]->(n)
			""";
	private static final String ADJUSTMENTS = """
			UNWIND $items AS a
			MATCH (d:DailyAttendance {tenantId: $tenantId, id: a.dailyId})
			MATCH (r:PayrollRun {tenantId: $tenantId, id: $runId})
			MERGE (x:Adjustment {tenantId: $tenantId, id: a.id}) SET x.kind = a.kind, x.punchId = a.punchId
			MERGE (x)-[:CORRECTS]->(d)
			MERGE (x)-[:SETTLED_IN]->(r)
			""";
	private final Driver driver;
	private final PayrollLineageQuery payroll;
	private final AttendanceLineageQuery attendance;
	LineageProjector(Driver driver, PayrollLineageQuery payroll, AttendanceLineageQuery attendance) {
		this.driver = driver; this.payroll = payroll; this.attendance = attendance;
	}

	@ApplicationModuleListener
	void on(PayrollRunLocked event) { rebuildRun(event.tenantId(), event.runId()); }

	/** Dựng (hoặc dựng lại, idempotent) đồ thị truy vết của một kỳ đã khóa; dùng cho event khóa kỳ và cho đối soát/backfill. */
	void rebuildRun(UUID tenantId, UUID runId) { rebuildRun(tenantId, payroll.lines(tenantId, runId)); }

	/** Như trên nhưng nhận sẵn dòng của kỳ (backfill đã đọc để thống kê, không đọc lại). */
	void rebuildRun(UUID tenantId, PayrollLineageQuery.RunLines run) {
		Map<UUID, List<PayrollLineageQuery.Line>> byEmployee = run.lines().stream().collect(Collectors.groupingBy(PayrollLineageQuery.Line::employeeId));
		List<UUID> employees = new ArrayList<>(byEmployee.keySet());
		for (int i = 0; i < employees.size(); i += CHUNK) {
			List<UUID> chunk = employees.subList(i, Math.min(employees.size(), i + CHUNK));
			var months = attendance.month(tenantId, run.year(), run.month(), chunk);
			try (Session session = driver.session()) {
				session.executeWriteWithoutResult(tx -> apply(tx, tenantId, run, chunk.stream().flatMap(e -> byEmployee.get(e).stream()).toList(), months));
			}
		}
	}

	static void apply(TransactionContext tx, UUID tenantId, PayrollLineageQuery.RunLines run, List<PayrollLineageQuery.Line> lines, List<AttendanceLineageQuery.Month> months) {
		String tenant = tenantId.toString();
		Map<String, Object> base = new HashMap<>();
		base.put("tenantId", tenant); base.put("runId", run.runId().toString()); base.put("year", run.year()); base.put("month", run.month());
		List<Map<String, Object>> lineRows = new ArrayList<>();
		Map<UUID, List<String>> attendanceLines = new HashMap<>();
		for (var l : lines) {
			lineRows.add(Map.of("id", l.lineId().toString(), "employeeId", l.employeeId().toString(), "code", l.componentCode(), "version", l.formulaVersion()));
			if (l.usesAttendance()) attendanceLines.computeIfAbsent(l.employeeId(), k -> new ArrayList<>()).add(l.lineId().toString());
		}
		tx.run(TENANT_LOCK, base);
		tx.run(LINES, with(base, "lines", lineRows));
		List<Map<String, Object>> salaryInputs = new ArrayList<>(), legalInputs = new ArrayList<>();
		for (var l : lines)
			for (var in : l.inputs()) {
				Map<String, Object> row = new HashMap<>();
				row.put("lineId", l.lineId().toString()); row.put("id", in.id().toString()); row.put("variable", in.variable());
				row.put("code", in.code()); row.put("effectiveFrom", in.effectiveFrom() == null ? null : in.effectiveFrom().toString()); row.put("origin", in.origin());
				(in.type().equals(PayrollLineageQuery.SALARY_RECORD) ? salaryInputs : legalInputs).add(row);
			}
		if (!salaryInputs.isEmpty()) tx.run(SALARY_INPUTS, with(base, "items", salaryInputs));
		if (!legalInputs.isEmpty()) tx.run(LEGAL_INPUTS, with(base, "items", legalInputs));
		List<Map<String, Object>> snapshots = new ArrayList<>(), days = new ArrayList<>(), punches = new ArrayList<>(), requests = new ArrayList<>(),
				rosters = new ArrayList<>(), adjustments = new ArrayList<>();
		for (var month : months) {
			String snapshot = month.snapshotId().toString(), employee = month.employeeId().toString();
			snapshots.add(Map.of("id", snapshot, "employeeId", employee, "lineIds", attendanceLines.getOrDefault(month.employeeId(), List.of())));
			for (var day : month.days()) {
				String dailyId = day.dailyId().toString();
				days.add(Map.of("id", dailyId, "snapshotId", snapshot, "employeeId", employee, "date", day.workDate().toString(), "origin", day.origin()));
				for (var source : day.sources()) {
					switch (source.kind()) {
						case AttendanceLineageQuery.PUNCH -> {
							String[] detail = source.detail().split("\\|");
							punches.add(Map.of("id", source.id().toString(), "dailyId", dailyId, "direction", detail[0], "source", detail[1], "at", source.at().toString()));
						}
						case AttendanceLineageQuery.REQUEST -> requests.add(Map.of("id", source.id().toString(), "dailyId", dailyId, "detail", source.detail()));
						default -> rosters.add(Map.of("id", source.id().toString(), "dailyId", dailyId, "date", day.workDate().toString()));
					}
				}
				for (var a : day.adjustments()) adjustments.add(Map.of("id", a.id().toString(), "dailyId", dailyId, "kind", a.kind(), "punchId", a.punchId().toString()));
			}
		}
		if (!snapshots.isEmpty()) tx.run(SNAPSHOTS, with(base, "snapshots", snapshots));
		if (!days.isEmpty()) tx.run(DAYS, with(base, "days", days));
		if (!punches.isEmpty()) tx.run(PUNCHES, with(base, "items", punches));
		if (!requests.isEmpty()) tx.run(REQUESTS, with(base, "items", requests));
		if (!rosters.isEmpty()) tx.run(ROSTERS, with(base, "items", rosters));
		if (!adjustments.isEmpty()) tx.run(ADJUSTMENTS, with(base, "items", adjustments));
	}

	private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
		Map<String, Object> p = new HashMap<>(base); p.put(key, value); return p;
	}
}
