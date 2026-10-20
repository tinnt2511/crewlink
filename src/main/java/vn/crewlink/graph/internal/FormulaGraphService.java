package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.platform.BusinessConflictException;

/**
 * Đồ thị công thức lương: thứ tự tính, phát hiện vòng lặp và phân tích tác động. Cypher chỉ nạp cạnh/phiên bản; việc duyệt đồ thị làm trong
 * Java (O(V+E)) vì duyệt đường đi không giới hạn bằng Cypher có thể nổ tổ hợp trên đồ thị phụ thuộc dạng kim cương.
 * <p>
 * Chặn lưu công thức tạo vòng lặp nằm ở payroll (Postgres là nguồn gốc, và cấu hình lương không được hỏng khi Neo4j lỗi); đây là phần
 * phân tích/kiểm tra trên read model. Thứ tự tính dùng đúng thuật toán của engine (DFS hậu thứ tự theo {@code sortOrder, code}, phụ thuộc theo
 * thứ tự biến trong công thức) trên phiên bản hiệu lực tại ngày, nên khớp {@code PayrollComponentOrder}.
 */
@Service
class FormulaGraphService {
	private static final String COMPONENTS = "MATCH (c:PayComponent {tenantId: $tenantId}) RETURN c.code AS code, c.name AS name, c.kind AS kind";
	private static final String EDGES = """
			MATCH (a:PayComponent {tenantId: $tenantId})-[:DEPENDS_ON]->(b)
			RETURN a.code AS from, b.code AS to
			""";
	private static final String EFFECTIVE = """
			MATCH (v:FormulaVersion {tenantId: $tenantId})-[:OF]->(c:PayComponent)
			WHERE v.effectiveFrom <= $date AND (v.effectiveTo IS NULL OR v.effectiveTo > $date)
			RETURN c.code AS code, c.name AS name, c.kind AS kind, coalesce(c.sortOrder, 0) AS sortOrder, v.refs AS refs
			ORDER BY sortOrder, code
			""";
	private static final String VARIABLES = "MATCH (v:Variable {tenantId: $tenantId}) RETURN v.code AS code";
	private static final String TARGET = """
			MATCH (n {tenantId: $tenantId}) WHERE (n:PayComponent OR n:Variable) AND n.code = $code
			RETURN head(labels(n)) AS kind
			""";

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	FormulaGraphService(Neo4jReader neo4j, DataScopeService scopes, EmployeeQuery employees) {
		this.neo4j = neo4j; this.scopes = scopes; this.employees = employees;
	}

	FormulaOrder order(UUID tenantId, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		Map<String, Object> params = Map.of("tenantId", tenantId.toString(), "date", date.toString());
		Map<String, ComponentStep> byCode = new LinkedHashMap<>();
		for (Record r : neo4j.read(EFFECTIVE, params))
			byCode.put(r.get("code").asString(), new ComponentStep(r.get("code").asString(), r.get("name").asString(null), r.get("kind").asString(null),
					r.get("sortOrder").asInt(), r.get("refs").asList(v -> v.asString())));
		if (byCode.isEmpty()) throw new NoSuchElementException("Chưa có thành phần lương hiệu lực tại ngày " + date);
		Set<String> variables = new HashSet<>();
		for (Record r : neo4j.read(VARIABLES, Map.of("tenantId", tenantId.toString()))) variables.add(r.get("code").asString());

		Map<String, List<String>> deps = new LinkedHashMap<>();
		byCode.forEach((code, step) -> deps.put(code, step.dependsOn()));
		List<String> unresolved = new ArrayList<>();
		deps.forEach((code, refs) -> refs.stream().filter(ref -> !deps.containsKey(ref) && !variables.contains(ref)).forEach(ref -> unresolved.add(code + " → " + ref)));
		List<ComponentStep> ordered = new ArrayList<>();
		Set<String> done = new LinkedHashSet<>(), visiting = new LinkedHashSet<>();
		for (String node : deps.keySet()) visit(node, deps, done, visiting, ordered, byCode);
		return new FormulaOrder(date, ordered, unresolved);
	}

	/** Cùng thuật toán và thứ tự duyệt với {@code Formula.topologicalOrder} của engine lương. */
	private static void visit(String node, Map<String, List<String>> deps, Set<String> done, Set<String> visiting, List<ComponentStep> order,
			Map<String, ComponentStep> byCode) {
		if (done.contains(node)) return;
		if (!visiting.add(node)) throw new BusinessConflictException("Công thức tham chiếu vòng: " + String.join(" → ", visiting) + " → " + node);
		for (String dependency : deps.getOrDefault(node, List.of()))
			if (deps.containsKey(dependency)) visit(dependency, deps, done, visiting, order, byCode);
		visiting.remove(node);
		done.add(node);
		order.add(byCode.get(node));
	}

	/** Các vòng phụ thuộc đang có trong đồ thị (tối đa 5, mỗi back-edge một đường đi). Rỗng nghĩa là đồ thị là DAG. */
	List<FormulaCycle> cycles(UUID tenantId) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		Map<String, Set<String>> adjacency = adjacency(tenantId);
		List<FormulaCycle> found = new ArrayList<>();
		Set<String> done = new HashSet<>();
		for (String start : new ArrayList<>(adjacency.keySet())) {
			if (done.contains(start) || found.size() >= 5) continue;
			dfs(start, adjacency, done, new ArrayList<>(), new HashSet<>(), found);
		}
		return found;
	}

	private static void dfs(String node, Map<String, Set<String>> adjacency, Set<String> done, List<String> path, Set<String> onPath, List<FormulaCycle> found) {
		if (found.size() >= 5 || done.contains(node)) return;
		path.add(node); onPath.add(node);
		for (String next : adjacency.getOrDefault(node, Set.of())) {
			if (onPath.contains(next)) {
				List<String> cycle = new ArrayList<>(path.subList(path.indexOf(next), path.size())); cycle.add(next);
				found.add(new FormulaCycle(cycle));
			}
			else dfs(next, adjacency, done, path, onPath, found);
		}
		path.remove(path.size() - 1); onPath.remove(node); done.add(node);
	}

	FormulaImpact impact(UUID tenantId, String code) {
		scopes.requireCompany(GraphPermissions.GRAPH_PAYROLL_QUERY, tenantId);
		List<Record> target = neo4j.read(TARGET, Map.of("tenantId", tenantId.toString(), "code", code));
		if (target.isEmpty()) throw new NoSuchElementException("Không tìm thấy thành phần hoặc biến: " + code);
		Map<String, Set<String>> dependents = new HashMap<>(); // đích → những thành phần phụ thuộc trực tiếp vào nó
		for (var e : adjacency(tenantId).entrySet()) for (String to : e.getValue()) dependents.computeIfAbsent(to, k -> new LinkedHashSet<>()).add(e.getKey());
		Map<String, ComponentStep> meta = new HashMap<>();
		for (Record r : neo4j.read(COMPONENTS, Map.of("tenantId", tenantId.toString())))
			meta.put(r.get("code").asString(), new ComponentStep(r.get("code").asString(), r.get("name").asString(null), r.get("kind").asString(null), 0, List.of()));
		Map<String, Integer> depth = new LinkedHashMap<>();
		Deque<String> queue = new ArrayDeque<>(); queue.add(code); depth.put(code, 0);
		while (!queue.isEmpty()) {
			String current = queue.poll();
			for (String dependent : dependents.getOrDefault(current, Set.of()))
				if (!depth.containsKey(dependent)) { depth.put(dependent, depth.get(current) + 1); queue.add(dependent); }
		}
		depth.remove(code);
		List<ImpactedComponent> components = depth.entrySet().stream().map(e -> {
			ComponentStep m = meta.get(e.getKey());
			return new ImpactedComponent(e.getKey(), m == null ? null : m.name(), m == null ? null : m.kind(), e.getValue());
		}).sorted(Comparator.comparingInt(ImpactedComponent::depth).thenComparing(ImpactedComponent::code)).toList();
		return new FormulaImpact(code, target.getFirst().get("kind").asString(), components, employees.activeSummaries(tenantId).size(), "TENANT");
	}

	/** Cạnh phụ thuộc giữa các thành phần (bỏ cạnh tới biến hệ thống), nguồn → các đích. */
	private Map<String, Set<String>> adjacency(UUID tenantId) {
		Map<String, Set<String>> adjacency = new LinkedHashMap<>();
		Set<String> componentCodes = new HashSet<>();
		Map<String, Object> params = Map.of("tenantId", tenantId.toString());
		for (Record r : neo4j.read(COMPONENTS, params)) componentCodes.add(r.get("code").asString());
		for (String code : componentCodes) adjacency.put(code, new LinkedHashSet<>());
		for (Record r : neo4j.read(EDGES, params)) adjacency.computeIfAbsent(r.get("from").asString(), k -> new LinkedHashSet<>()).add(r.get("to").asString());
		return adjacency;
	}
}
