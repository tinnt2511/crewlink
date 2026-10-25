package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Cây nguồn gốc của một dòng lương và truy vấn ngược "chỉnh sửa này ảnh hưởng kỳ lương nào". Cấu trúc cố định nên duyệt theo từng tầng
 * (mỗi tầng một truy vấn theo nhãn của tầng cha, dùng được chỉ mục khóa): dòng → công thức + hồ sơ lương/tham số pháp lý + bảng công (tầng 1) → ngày công (tầng 2) → log/đơn/phân ca (tầng 3).
 * Dòng lương không dùng biến bảng công chỉ có tầng công thức.
 */
@Service
class PayslipLineageService {
	static final int MAX_DEPTH = 3;
	private static final Set<String> HIDDEN = Set.of("tenantId", "id");
	private static final String LINE = """
			MATCH (pl:PayslipLine {tenantId: $tenantId, id: $lineId})
			OPTIONAL MATCH (pl)-[:IN_RUN]->(r:PayrollRun)
			RETURN pl.employeeId AS employeeId, pl.componentCode AS code, pl.formulaVersion AS version, r.id AS runId, r.year AS year, r.month AS month
			""";
	private static final String LEVEL_1 = """
			MATCH (pl:PayslipLine {tenantId: $tenantId, id: $lineId})-[r:USES_FORMULA|FROM_SNAPSHOT|USES_INPUT]->(b)
			RETURN labels(b)[0] AS kind, b.id AS id, properties(b) AS props, r.variable AS variable
			""";
	private static final String FORMULA_BY_PROPS = """
			MATCH (v:FormulaVersion {tenantId: $tenantId, version: $version})-[:OF]->(c:PayComponent {tenantId: $tenantId, code: $code})
			RETURN 'FormulaVersion' AS kind, v.id AS id, properties(v) AS props, c.name AS componentName
			""";
	private static final String DAYS = """
			UNWIND $ids AS id
			MATCH (a:TimesheetSnapshot {tenantId: $tenantId, id: id})-[:AGGREGATES]->(b:DailyAttendance)
			RETURN a.id AS parent, 'DailyAttendance' AS kind, b.id AS id, properties(b) AS props
			""";
	private static final String SOURCES = """
			UNWIND $ids AS id
			MATCH (a:DailyAttendance {tenantId: $tenantId, id: id})-[:DERIVED_FROM]->(b)
			RETURN a.id AS parent, labels(b)[0] AS kind, b.id AS id, properties(b) AS props
			""";
	private static final String BY_ADJUSTMENT = """
			MATCH (a:Adjustment {tenantId: $tenantId, id: $adjustmentId})-[:CORRECTS]->(d:DailyAttendance)
			RETURN d.employeeId AS employeeId, d.workDate AS date, d.id AS dailyId
			""";
	private static final String RUNS_OF_DAY = """
			MATCH (d:DailyAttendance {tenantId: $tenantId, id: $dailyId})<-[:AGGREGATES]-(:TimesheetSnapshot)<-[:FROM_SNAPSHOT]-(pl:PayslipLine)-[:IN_RUN]->(r:PayrollRun)
			RETURN r.id AS runId, r.year AS year, r.month AS month, collect(DISTINCT pl.id) AS lineIds ORDER BY year, month
			""";
	private static final String DAY_NODE = """
			MATCH (d:DailyAttendance {tenantId: $tenantId, employeeId: $employeeId, workDate: $date}) RETURN d.id AS dailyId
			""";

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	PayslipLineageService(Neo4jReader neo4j, DataScopeService scopes, EmployeeQuery employees) { this.neo4j = neo4j; this.scopes = scopes; this.employees = employees; }

	@SuppressWarnings("unchecked")
	PayslipLineLineage lineage(UUID tenantId, UUID lineId, int depth, boolean self) {
		if (depth < 1 || depth > MAX_DEPTH) throw new IllegalArgumentException("depth phải trong 1.." + MAX_DEPTH);
		String tenant = tenantId.toString();
		List<Record> head = neo4j.read(LINE, Map.of("tenantId", tenant, "lineId", lineId.toString()));
		if (head.isEmpty()) throw new NoSuchElementException("Không tìm thấy dòng lương trong đồ thị truy vết: " + lineId);
		Record line = head.getFirst();
		UUID employeeId = UUID.fromString(line.get("employeeId").asString());
		authorize(tenantId, employeeId, self);
		String code = line.get("code").asString(); int version = line.get("version").asInt();

		List<LineageNode> level1 = new ArrayList<>();
		boolean hasFormula = false;
		Map<String, LineageNode> snapshots = new LinkedHashMap<>();
		for (Record r : neo4j.read(LEVEL_1, Map.of("tenantId", tenant, "lineId", lineId.toString()))) {
			var node = node(r.get("kind").asString(), r.get("id").asString(), r.get("props").asMap());
			if (r.get("variable").isNull()) level1.add(node);
			else { // USES_INPUT: một hồ sơ lương/tham số có thể được nhiều biến lấy, gộp vào một nút với danh sách biến
				var existing = level1.stream().filter(n -> n.kind().equals(node.kind()) && n.id().equals(node.id())).findFirst().orElse(null);
				if (existing == null) { node.detail().put("variables", new ArrayList<String>()); level1.add(node); existing = node; }
				((List<String>) existing.detail().get("variables")).add(r.get("variable").asString());
			}
			if (node.kind().equals("FormulaVersion")) hasFormula = true;
			if (node.kind().equals("TimesheetSnapshot")) snapshots.put(node.id(), node);
		}
		if (!hasFormula) // cạnh USES_FORMULA có thể chưa dựng nếu FormulaChanged đến sau lúc khóa: tra theo mã + phiên bản
			for (Record r : neo4j.read(FORMULA_BY_PROPS, Map.of("tenantId", tenant, "version", version, "code", code))) {
				Map<String, Object> props = new HashMap<>(r.get("props").asMap()); props.put("componentName", r.get("componentName").asString(null));
				level1.add(node("FormulaVersion", r.get("id").asString(), props));
			}
		if (depth >= 2 && !snapshots.isEmpty()) {
			Map<String, LineageNode> days = new LinkedHashMap<>();
			for (Record r : neo4j.read(DAYS, Map.of("tenantId", tenant, "ids", new ArrayList<>(snapshots.keySet())))) {
				var day = node(r.get("kind").asString(), r.get("id").asString(), r.get("props").asMap());
				snapshots.get(r.get("parent").asString()).children().add(day);
				days.put(day.id(), day);
			}
			snapshots.values().forEach(s -> s.children().sort(Comparator.comparing(c -> String.valueOf(c.detail().get("workDate")))));
			if (depth >= 3 && !days.isEmpty())
				for (Record r : neo4j.read(SOURCES, Map.of("tenantId", tenant, "ids", new ArrayList<>(days.keySet()))))
					days.get(r.get("parent").asString()).children().add(node(r.get("kind").asString(), r.get("id").asString(), r.get("props").asMap()));
			days.values().forEach(d -> d.children().sort(Comparator.comparing((LineageNode c) -> c.kind()).thenComparing(c -> String.valueOf(c.detail().get("occurredAt")))));
		}
		var tree = new LineageNode("PayslipLine", lineId.toString(), Map.of("componentCode", code, "formulaVersion", version), level1);
		return new PayslipLineLineage(lineId, employeeId, code, version, line.get("runId").isNull() ? null : UUID.fromString(line.get("runId").asString()),
				line.get("year").isNull() ? null : line.get("year").asInt(), line.get("month").isNull() ? null : line.get("month").asInt(), depth, tree);
	}

	/** Chỉnh sửa công (theo mã điều chỉnh) hoặc ngày công của nhân viên ảnh hưởng tới kỳ lương nào; rỗng nếu tháng đó chưa được quyết toán ở kỳ lương khóa nào. */
	AffectedRuns affected(UUID tenantId, UUID employeeId, LocalDate date, UUID adjustmentId) {
		scopes.requireCompany(GraphPermissions.GRAPH_LINEAGE_QUERY, tenantId);
		String tenant = tenantId.toString();
		String dailyId;
		if (adjustmentId != null) {
			List<Record> adjustment = neo4j.read(BY_ADJUSTMENT, Map.of("tenantId", tenant, "adjustmentId", adjustmentId.toString()));
			if (adjustment.isEmpty()) throw new NoSuchElementException("Không tìm thấy điều chỉnh trong đồ thị truy vết: " + adjustmentId);
			employeeId = UUID.fromString(adjustment.getFirst().get("employeeId").asString());
			date = LocalDate.parse(adjustment.getFirst().get("date").asString());
			dailyId = adjustment.getFirst().get("dailyId").asString();
		}
		else {
			if (employeeId == null || date == null) throw new IllegalArgumentException("Cần adjustmentId hoặc cả employeeId và date");
			if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc công ty khác");
			List<Record> day = neo4j.read(DAY_NODE, Map.of("tenantId", tenant, "employeeId", employeeId.toString(), "date", date.toString()));
			dailyId = day.isEmpty() ? null : day.getFirst().get("dailyId").asString();
		}
		List<AffectedRun> runs = new ArrayList<>();
		if (dailyId != null)
			for (Record r : neo4j.read(RUNS_OF_DAY, Map.of("tenantId", tenant, "dailyId", dailyId)))
				runs.add(new AffectedRun(UUID.fromString(r.get("runId").asString()), r.get("year").asInt(), r.get("month").asInt(),
						r.get("lineIds").asList(v -> UUID.fromString(v.asString()))));
		return new AffectedRuns(employeeId, date, adjustmentId, runs);
	}

	private void authorize(UUID tenantId, UUID employeeId, boolean self) {
		if (!self) { scopes.requireCompany(GraphPermissions.GRAPH_LINEAGE_QUERY, tenantId); return; }
		UUID me = scopes.grants(GraphPermissions.GRAPH_LINEAGE_SELF).stream().map(DataScopeService.Grant::employeeId).filter(id -> id != null).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên"));
		if (!me.equals(employeeId) || !employees.summary(me).tenantId().equals(tenantId)) throw new AccessDeniedException("Chỉ được xem nguồn gốc dòng lương của chính mình");
	}

	private static LineageNode node(String kind, String id, Map<String, Object> props) {
		Map<String, Object> detail = new LinkedHashMap<>();
		props.forEach((k, v) -> { if (!HIDDEN.contains(k)) detail.put(k, v); });
		return new LineageNode(kind, id, detail, new ArrayList<>());
	}
}
