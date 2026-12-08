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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Báo cáo kỹ năng "điểm đơn lẻ". Degree = số người giữ + số dây chuyền yêu cầu. Betweenness tính bằng thuật toán
 * Brandes trên đồ thị Employee–Skill–Line vô hướng của tenant: tính trong ứng dụng vì đồ thị theo tenant đủ nhỏ; dữ liệu đọc thẳng từ Postgres.
 */
@Service
class SkillRiskService {
	private static final String SKILLS = """
			SELECT s.id, s.code, s.name,
			       (SELECT count(*) FROM roster_employee_skills k JOIN roster_employee_skill_profiles p ON p.id = k.profile_id
			         WHERE k.skill_id = s.id AND p.tenant_id = :tenantId) AS holders,
			       (SELECT count(*) FROM roster_line_requirements r JOIN roster_lines l ON l.id = r.line_id
			         WHERE r.skill_id = s.id AND l.tenant_id = :tenantId) AS lines,
			       (SELECT min(q.qualified) FROM (
			            SELECT (SELECT count(*) FROM roster_employee_skills k JOIN roster_employee_skill_profiles p ON p.id = k.profile_id
			                     WHERE k.skill_id = s.id AND p.tenant_id = :tenantId AND k.level >= r.min_level) AS qualified
			              FROM roster_line_requirements r JOIN roster_lines l ON l.id = r.line_id
			             WHERE r.skill_id = s.id AND l.tenant_id = :tenantId) q) AS min_qualified
			  FROM roster_skills s WHERE s.tenant_id = :tenantId
			""";
	private static final String SKILL_HOLDERS = """
			SELECT p.employee_id, k.skill_id FROM roster_employee_skills k JOIN roster_employee_skill_profiles p ON p.id = k.profile_id
			 WHERE p.tenant_id = :tenantId
			""";
	private static final String SKILL_LINES = """
			SELECT r.line_id, r.skill_id FROM roster_line_requirements r JOIN roster_lines l ON l.id = r.line_id WHERE l.tenant_id = :tenantId
			""";

	/** Người đã đủ mọi kỹ năng còn lại của dây chuyền và chỉ thiếu đúng một cấp ở kỹ năng này: đào tạo thêm một cấp là thành người đủ điều kiện. */
	private static final String ONE_LEVEL_SHORT = """
			SELECT l.id AS line_id, l.name AS line_name, s.id AS skill_id, s.code AS skill_code, s.name AS skill_name,
			       r.min_level AS required_level, p.employee_id
			  FROM roster_line_requirements r
			  JOIN roster_lines l ON l.id = r.line_id AND l.tenant_id = :tenantId
			  JOIN roster_skills s ON s.id = r.skill_id
			  JOIN roster_employee_skills k ON k.skill_id = s.id AND k.level = r.min_level - 1
			  JOIN roster_employee_skill_profiles p ON p.id = k.profile_id AND p.tenant_id = :tenantId
			 WHERE NOT EXISTS (
			       SELECT 1 FROM roster_line_requirements r2
			        WHERE r2.line_id = l.id AND r2.skill_id <> s.id
			          AND NOT EXISTS (SELECT 1 FROM roster_employee_skills k2
			                           WHERE k2.profile_id = p.id AND k2.skill_id = r2.skill_id AND k2.level >= r2.min_level))
			""";
	private record ShortRow(String lineId, String lineName, String skillId, String skillCode, String skillName, int requiredLevel, String employeeId) {}

	private final JdbcClient jdbc;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	SkillRiskService(JdbcClient jdbc, DataScopeService scopes, EmployeeQuery employees) { this.jdbc = jdbc; this.scopes = scopes; this.employees = employees; }

	/** Gợi ý đào tạo chéo: kỹ năng điểm đơn lẻ trước, mỗi dòng là một người cần tăng thêm đúng một cấp để đủ điều kiện một dây chuyền. */
	List<CrossTrainingSuggestion> crossTraining(UUID tenantId) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		Map<UUID, Boolean> singlePoint = new HashMap<>();
		report(tenantId).forEach(r -> singlePoint.put(r.skillId(), r.singlePoint()));
		List<ShortRow> rows = jdbc.sql(ONE_LEVEL_SHORT).param("tenantId", tenantId)
				.query((rs, i) -> new ShortRow(rs.getString("line_id"), rs.getString("line_name"), rs.getString("skill_id"), rs.getString("skill_code"),
						rs.getString("skill_name"), rs.getInt("required_level"), rs.getString("employee_id"))).list();
		Map<UUID, EmployeeQuery.Summary> people = new HashMap<>();
		employees.summaries(rows.stream().map(r -> UUID.fromString(r.employeeId())).collect(java.util.stream.Collectors.toSet()))
				.forEach(s -> { if ("ACTIVE".equals(s.status()) && tenantId.equals(s.tenantId())) people.put(s.id(), s); });
		List<CrossTrainingSuggestion> result = new ArrayList<>();
		for (ShortRow r : rows) {
			var person = people.get(UUID.fromString(r.employeeId()));
			if (person == null) continue;
			UUID skillId = UUID.fromString(r.skillId());
			int required = r.requiredLevel();
			result.add(new CrossTrainingSuggestion(skillId, r.skillCode(), r.skillName(), singlePoint.getOrDefault(skillId, false),
					UUID.fromString(r.lineId()), r.lineName(), required, required - 1, person.id(), person.code(), person.fullName()));
		}
		result.sort(Comparator.comparing(CrossTrainingSuggestion::singlePoint).reversed().thenComparing(CrossTrainingSuggestion::skillCode).thenComparing(CrossTrainingSuggestion::employeeCode));
		return result;
	}

	List<SkillRisk> report(UUID tenantId) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		List<String[]> edges = new ArrayList<>();
		jdbc.sql(SKILL_HOLDERS).param("tenantId", tenantId).query((rs, i) -> edges.add(new String[] { rs.getString(1), rs.getString(2) })).list();
		jdbc.sql(SKILL_LINES).param("tenantId", tenantId).query((rs, i) -> edges.add(new String[] { "L:" + rs.getString(1), rs.getString(2) })).list();
		Map<String, Double> betweenness = betweenness(edges);
		List<SkillRisk> result = new ArrayList<>();
		jdbc.sql(SKILLS).param("tenantId", tenantId).query((rs, i) -> {
			String id = rs.getString("id");
			int lines = rs.getInt("lines");
			int minQualified = rs.getObject("min_qualified") == null ? Integer.MAX_VALUE : rs.getInt("min_qualified");
			result.add(new SkillRisk(UUID.fromString(id), rs.getString("code"), rs.getString("name"), rs.getInt("holders"),
					lines, lines == 0 ? 0 : minQualified, betweenness.getOrDefault(id, 0.0), lines > 0 && minQualified <= 1));
			return null;
		}).list();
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
