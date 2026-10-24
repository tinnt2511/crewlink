package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.neo4j.driver.Record;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.policy.PolicyTargetTypes;
import vn.crewlink.policy.PolicyTypes;

/**
 * Chính sách cụ thể nhất trên đồ thị: cá nhân > vị trí > đơn vị gần nhất (đi lên {@code PARENT_OF}) > công ty, kèm nguồn gốc
 * (cấp nào, đối tượng nào, hiệu lực từ ngày nào, cách bao nhiêu cấp). Kết quả cùng hình dạng và cùng thứ tự với bộ phân giải tham chiếu
 * trên Postgres ({@code PolicyQuery.resolve}), kể cả cây tổ chức đã đổi giữa các ngày (cạnh cha theo hiệu lực); khác biệt chỉ có thể do read model trễ.
 */
@Service
class PolicyResolutionService {
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String CONTEXT = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})
			OPTIONAL MATCH (e)-[a:ASSIGNED_TO]->(u:OrgUnit) WHERE coalesce(a.canceled, false) = false AND a.effectiveFrom <= $date AND (a.effectiveTo IS NULL OR a.effectiveTo > $date)
			OPTIONAL MATCH (e)-[h:HOLDS]->(pos:Position) WHERE coalesce(h.canceled, false) = false AND h.effectiveFrom <= $date AND (h.effectiveTo IS NULL OR h.effectiveTo > $date)
			RETURN u.id AS unitId, pos.id AS positionId ORDER BY a.effectiveFrom DESC, h.effectiveFrom DESC LIMIT 1
			""";
	private static final String ANCESTORS = """
			MATCH path = (anc:OrgUnit)-[:PARENT_OF*0..12]->(u:OrgUnit {tenantId: $tenantId, id: $unitId})
			WHERE all(r IN relationships(path) WHERE r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date))
			RETURN anc.id AS id, length(path) AS depth ORDER BY depth
			""";
	private static final String CANDIDATES = """
			MATCH (p:Policy {tenantId: $tenantId, type: $type})-[r:APPLIES_TO]->(x)
			WHERE x.tenantId = $tenantId AND x.id IN $targetIds AND r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date)
			RETURN p.id AS policyId, p.name AS name, p.value AS value, r.level AS level, x.id AS targetId, r.assignmentId AS assignmentId,
			       r.effectiveFrom AS effectiveFrom, r.effectiveTo AS effectiveTo
			""";
	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	PolicyResolutionService(Neo4jReader neo4j, DataScopeService scopes, EmployeeQuery employees) {
		this.neo4j = neo4j; this.scopes = scopes; this.employees = employees;
	}

	PolicyResolution resolve(UUID tenantId, UUID employeeId, String type, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_POLICY_QUERY, tenantId);
		if (!PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc công ty khác");
		String tenant = tenantId.toString(), employee = employeeId.toString(), day = date.toString();
		List<Record> context = neo4j.read(CONTEXT, Map.of("tenantId", tenant, "employeeId", employee, "date", day));
		String unit = context.isEmpty() ? null : context.getFirst().get("unitId").asString(null);
		String position = context.isEmpty() ? null : context.getFirst().get("positionId").asString(null);
		Map<String, Integer> depthOfUnit = new HashMap<>();
		if (unit != null)
			for (Record r : neo4j.read(ANCESTORS, Map.of("tenantId", tenant, "unitId", unit, "date", day))) depthOfUnit.putIfAbsent(r.get("id").asString(), r.get("depth").asInt());
		List<String> targets = new ArrayList<>(List.of(employee, tenant));
		if (position != null) targets.add(position);
		targets.addAll(depthOfUnit.keySet());
		List<PolicyResolution.Candidate> candidates = new ArrayList<>();
		Map<String, String> values = new HashMap<>();
		for (Record r : neo4j.read(CANDIDATES, Map.of("tenantId", tenant, "type", type, "targetIds", targets, "date", day))) {
			String level = r.get("level").asString(), target = r.get("targetId").asString();
			values.put(r.get("policyId").asString(), r.get("value").asString("{}"));
			candidates.add(new PolicyResolution.Candidate(UUID.fromString(r.get("policyId").asString()), r.get("name").asString(), level, UUID.fromString(target),
					PolicyTargetTypes.ORG_UNIT.equals(level) ? depthOfUnit.getOrDefault(target, 0) : 0, UUID.fromString(r.get("assignmentId").asString()),
					LocalDate.parse(r.get("effectiveFrom").asString()), r.get("effectiveTo").isNull() ? null : LocalDate.parse(r.get("effectiveTo").asString())));
		}
		if (candidates.isEmpty()) throw new NoSuchElementException("Không có chính sách nào áp dụng");
		candidates.sort(Comparator.comparingInt(PolicyResolution.Candidate::rank));
		var winner = candidates.getFirst();
		return new PolicyResolution(winner.policyId(), type, winner.policyName(), value(values.get(winner.policyId().toString())), List.copyOf(candidates));
	}

	/** Số nhân viên ACTIVE theo cấp của chính sách thắng (hoặc chưa có chính sách nào), cùng danh sách người chưa có (tối đa {@value #UNCOVERED_LIMIT}). */
	record PolicyCoverage(String type, LocalDate date, int activeEmployees, Map<String, Integer> byLevel, int uncovered, List<UUID> uncoveredEmployeeIds) {}
	static final int UNCOVERED_LIMIT = 200;
	private static final String EMPLOYEE_UNITS = """
			MATCH (e:Employee {tenantId: $tenantId})-[a:ASSIGNED_TO]->(u:OrgUnit)
			WHERE coalesce(a.canceled, false) = false AND a.effectiveFrom <= $date AND (a.effectiveTo IS NULL OR a.effectiveTo > $date)
			OPTIONAL MATCH (e)-[h:HOLDS]->(pos:Position) WHERE coalesce(h.canceled, false) = false AND h.effectiveFrom <= $date AND (h.effectiveTo IS NULL OR h.effectiveTo > $date)
			RETURN e.id AS employeeId, u.id AS unitId, pos.id AS positionId ORDER BY a.effectiveFrom DESC
			""";
	private static final String UNIT_ANCESTORS = """
			MATCH path = (anc:OrgUnit)-[:PARENT_OF*0..12]->(u:OrgUnit {tenantId: $tenantId})
			WHERE all(r IN relationships(path) WHERE r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date))
			RETURN u.id AS unitId, anc.id AS ancestorId
			""";
	private static final String POLICY_TARGETS = """
			MATCH (p:Policy {tenantId: $tenantId, type: $type})-[r:APPLIES_TO]->(x)
			WHERE x.tenantId = $tenantId AND r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date)
			RETURN r.level AS level, x.id AS targetId
			""";

	/** Phủ chính sách một loại tại một ngày, tính hàng loạt bằng ba truy vấn thay vì tra từng người. */
	PolicyCoverage coverage(UUID tenantId, String type, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_POLICY_QUERY, tenantId);
		if (!PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		String tenant = tenantId.toString(), day = date.toString();
		Map<String, Object> params = Map.of("tenantId", tenant, "type", type, "date", day);
		java.util.Set<String> employeeTargets = new java.util.HashSet<>(), positionTargets = new java.util.HashSet<>(), unitTargets = new java.util.HashSet<>();
		boolean tenantWide = false;
		for (Record r : neo4j.read(POLICY_TARGETS, params)) {
			String level = r.get("level").asString(), target = r.get("targetId").asString();
			switch (level) {
				case PolicyTargetTypes.EMPLOYEE -> employeeTargets.add(target);
				case PolicyTargetTypes.POSITION -> positionTargets.add(target);
				case PolicyTargetTypes.ORG_UNIT -> unitTargets.add(target);
				case PolicyTargetTypes.TENANT -> tenantWide = true;
				default -> { }
			}
		}
		Map<String, java.util.Set<String>> ancestorsOf = new HashMap<>();
		for (Record r : neo4j.read(UNIT_ANCESTORS, params)) ancestorsOf.computeIfAbsent(r.get("unitId").asString(), k -> new java.util.HashSet<>()).add(r.get("ancestorId").asString());
		Map<String, String[]> contextOf = new HashMap<>();
		for (Record r : neo4j.read(EMPLOYEE_UNITS, params)) contextOf.putIfAbsent(r.get("employeeId").asString(), new String[] { r.get("unitId").asString(null), r.get("positionId").asString(null) });
		List<UUID> ids = contextOf.keySet().stream().map(UUID::fromString).toList();
		Map<String, Integer> byLevel = new java.util.LinkedHashMap<>();
		for (String level : List.of(PolicyTargetTypes.EMPLOYEE, PolicyTargetTypes.POSITION, PolicyTargetTypes.ORG_UNIT, PolicyTargetTypes.TENANT)) byLevel.put(level, 0);
		List<UUID> uncovered = new ArrayList<>();
		int active = 0, uncoveredCount = 0;
		for (var summary : employees.summaries(ids)) {
			if (!"ACTIVE".equals(summary.status()) || !tenantId.equals(summary.tenantId())) continue;
			active++;
			String[] context = contextOf.get(summary.id().toString());
			String level = null;
			if (employeeTargets.contains(summary.id().toString())) level = PolicyTargetTypes.EMPLOYEE;
			else if (context[1] != null && positionTargets.contains(context[1])) level = PolicyTargetTypes.POSITION;
			else if (context[0] != null && ancestorsOf.getOrDefault(context[0], java.util.Set.of()).stream().anyMatch(unitTargets::contains)) level = PolicyTargetTypes.ORG_UNIT;
			else if (tenantWide) level = PolicyTargetTypes.TENANT;
			if (level != null) byLevel.merge(level, 1, Integer::sum);
			else { uncoveredCount++; if (uncovered.size() < UNCOVERED_LIMIT) uncovered.add(summary.id()); }
		}
		return new PolicyCoverage(type, date, active, byLevel, uncoveredCount, List.copyOf(uncovered));
	}

	private static Map<String, Object> value(String json) {
		try { return JSON.readValue(json, new TypeReference<Map<String, Object>>() {}); }
		catch (JsonProcessingException ex) { throw new IllegalStateException("Giá trị chính sách trong đồ thị không hợp lệ", ex); }
	}
}
