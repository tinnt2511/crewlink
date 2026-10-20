package vn.crewlink.graph.internal;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.springframework.stereotype.Service;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Báo cáo kỹ năng "điểm đơn lẻ". Degree = số người giữ + số dây chuyền yêu cầu. Betweenness tính bằng thuật toán
 * Brandes trên đồ thị Employee–Skill–Line vô hướng của tenant: Neo4j 5 Community không kèm GDS nên không gọi
 * {@code gds.betweenness}; đồ thị theo tenant đủ nhỏ để tính trong ứng dụng.
 */
@Service
class SkillRiskService {
	private static final String SKILLS = """
			MATCH (s:Skill {tenantId: $tenantId})
			RETURN s.id AS id, s.code AS code, s.name AS name,
			       size([(e:Employee {tenantId: $tenantId})-[:HAS_SKILL]->(s) | e]) AS holders,
			       size([(l:Line)-[:REQUIRES]->(s) | l]) AS lines,
			       [(l:Line)-[r:REQUIRES]->(s) | size([(e2:Employee {tenantId: $tenantId})-[h:HAS_SKILL]->(s) WHERE h.level >= r.minLevel | e2])] AS qualified
			""";
	private static final String SKILL_HOLDERS = "MATCH (e:Employee {tenantId: $tenantId})-[:HAS_SKILL]->(s:Skill {tenantId: $tenantId}) RETURN e.id AS a, s.id AS b";
	private static final String SKILL_LINES = "MATCH (l:Line {tenantId: $tenantId})-[:REQUIRES]->(s:Skill {tenantId: $tenantId}) RETURN l.id AS a, s.id AS b";

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	SkillRiskService(Neo4jReader neo4j, DataScopeService scopes) { this.neo4j = neo4j; this.scopes = scopes; }

	List<SkillRisk> report(UUID tenantId) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		Map<String, Object> params = Map.of("tenantId", tenantId.toString());
		List<String[]> edges = new ArrayList<>();
		for (Record r : neo4j.read(SKILL_HOLDERS, params)) edges.add(new String[] {r.get("a").asString(), r.get("b").asString()});
		for (Record r : neo4j.read(SKILL_LINES, params)) edges.add(new String[] {"L:" + r.get("a").asString(), r.get("b").asString()});
		Map<String, Double> betweenness = betweenness(edges);
		List<SkillRisk> result = new ArrayList<>();
		for (Record r : neo4j.read(SKILLS, params)) {
			String id = r.get("id").asString();
			List<Integer> qualified = r.get("qualified").asList(v -> v.asInt());
			int minQualified = qualified.stream().mapToInt(Integer::intValue).min().orElse(Integer.MAX_VALUE);
			int lines = r.get("lines").asInt();
			result.add(new SkillRisk(UUID.fromString(id), r.get("code").asString(), r.get("name").asString(), r.get("holders").asInt(),
					lines, lines == 0 ? 0 : minQualified, betweenness.getOrDefault(id, 0.0), lines > 0 && minQualified <= 1));
		}
		result.sort(Comparator.comparing(SkillRisk::singlePoint).reversed().thenComparing(Comparator.comparingDouble(SkillRisk::betweenness).reversed())
				.thenComparing(SkillRisk::code));
		return result;
	}

	/** Brandes, đồ thị vô hướng không trọng số, chuẩn hóa về [0,1] bằng (n-1)(n-2)/2. */
	static Map<String, Double> betweenness(List<String[]> edges) {
		Map<String, Set<String>> adjacent = new HashMap<>();
		for (String[] e : edges) {
			adjacent.computeIfAbsent(e[0], k -> new HashSet<>()).add(e[1]);
			adjacent.computeIfAbsent(e[1], k -> new HashSet<>()).add(e[0]);
		}
		Map<String, Double> score = new HashMap<>();
		adjacent.keySet().forEach(v -> score.put(v, 0.0));
		for (String source : adjacent.keySet()) {
			Deque<String> order = new ArrayDeque<>(), queue = new ArrayDeque<>();
			Map<String, List<String>> predecessors = new HashMap<>();
			Map<String, Integer> distance = new HashMap<>();
			Map<String, Double> paths = new HashMap<>(), dependency = new HashMap<>();
			distance.put(source, 0); paths.put(source, 1.0); queue.add(source);
			while (!queue.isEmpty()) {
				String v = queue.poll(); order.push(v);
				for (String w : adjacent.get(v)) {
					if (!distance.containsKey(w)) { distance.put(w, distance.get(v) + 1); queue.add(w); }
					if (distance.get(w) == distance.get(v) + 1) {
						paths.merge(w, paths.get(v), Double::sum);
						predecessors.computeIfAbsent(w, k -> new ArrayList<>()).add(v);
					}
				}
			}
			while (!order.isEmpty()) {
				String w = order.pop();
				for (String v : predecessors.getOrDefault(w, List.of()))
					dependency.merge(v, paths.get(v) / paths.get(w) * (1 + dependency.getOrDefault(w, 0.0)), Double::sum);
				if (!w.equals(source)) score.merge(w, dependency.getOrDefault(w, 0.0), Double::sum);
			}
		}
		int n = adjacent.size();
		double norm = n > 2 ? (n - 1.0) * (n - 2.0) : 1.0;
		// Mỗi cặp được đếm 2 lần (từ hai đầu) trong đồ thị vô hướng nên chia 2 trước khi chuẩn hóa.
		score.replaceAll((k, v) -> v / 2.0 / (norm / 2.0));
		return score;
	}
}
