package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.neo4j.driver.Record;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Mô phỏng chuyển một đơn vị sang đơn vị cha khác (chỉ đọc, không ghi gì): người quản lý nào mất hoặc được thêm phạm vi nhìn thấy nhân viên của
 * đơn vị đó và các đơn vị con. Phạm vi của người quản lý là mọi nhân viên thuộc đơn vị họ đứng đầu và các đơn vị cháu, nên chỉ trưởng các đơn vị tổ tiên
 * (cũ và mới) bị ảnh hưởng. Chưa mô phỏng được chuỗi người duyệt, chính sách gán theo đơn vị hay quyền theo vai trò; đó là các bước kế tiếp.
 */
@Service
class RestructureSimulationService {
	private static final String UNITS = """
			MATCH (o:OrgUnit {tenantId: $tenantId})
			WHERE o.effectiveFrom <= $date AND (o.effectiveTo IS NULL OR o.effectiveTo > $date)
			RETURN o.id AS id, o.name AS name
			""";
	private static final String PARENTS = """
			MATCH (p:OrgUnit {tenantId: $tenantId})-[r:PARENT_OF]->(c:OrgUnit {tenantId: $tenantId})
			WHERE r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date)
			RETURN p.id AS parentId, c.id AS childId
			""";
	private static final String HEADS = """
			MATCH (m:Employee {tenantId: $tenantId})-[g:MANAGES]->(o:OrgUnit {tenantId: $tenantId})
			WHERE g.effectiveFrom <= $date AND (g.effectiveTo IS NULL OR g.effectiveTo > $date)
			RETURN o.id AS unitId, m.id AS headId
			""";
	private static final String MEMBERS = """
			MATCH (e:Employee {tenantId: $tenantId})-[a:ASSIGNED_TO]->(o:OrgUnit {tenantId: $tenantId})
			WHERE coalesce(a.canceled, false) = false AND a.effectiveFrom <= $date AND (a.effectiveTo IS NULL OR a.effectiveTo > $date)
			RETURN o.id AS unitId, e.id AS employeeId
			""";

	record UnitRef(UUID id, String name) {}
	record ScopeChange(UUID managerEmployeeId, String managerName, UnitRef viaUnit) {}
	record Simulation(UnitRef unit, UnitRef currentParent, UnitRef newParent, int movedUnits, int movedEmployees, List<ScopeChange> losing, List<ScopeChange> gaining) {}

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	RestructureSimulationService(Neo4jReader neo4j, DataScopeService scopes, EmployeeQuery employees) { this.neo4j = neo4j; this.scopes = scopes; this.employees = employees; }

	Simulation moveUnit(UUID tenantId, UUID unitId, UUID newParentId, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_SCOPE_QUERY, tenantId);
		Map<String, Object> params = Map.of("tenantId", tenantId.toString(), "date", date.toString());
		Map<String, String> names = new HashMap<>();
		for (Record r : neo4j.read(UNITS, params)) names.put(r.get("id").asString(), r.get("name").asString(null));
		String unit = unitId.toString(), target = newParentId == null ? null : newParentId.toString();
		if (!names.containsKey(unit)) throw new IllegalArgumentException("Không tìm thấy đơn vị tại ngày đã chọn");
		if (target != null && !names.containsKey(target)) throw new IllegalArgumentException("Không tìm thấy đơn vị cha mới tại ngày đã chọn");
		Map<String, String> parentOf = new HashMap<>();
		Map<String, List<String>> childrenOf = new HashMap<>();
		for (Record r : neo4j.read(PARENTS, params)) {
			String p = r.get("parentId").asString(), c = r.get("childId").asString();
			parentOf.putIfAbsent(c, p);
			childrenOf.computeIfAbsent(p, k -> new ArrayList<>()).add(c);
		}
		Set<String> subtree = new LinkedHashSet<>();
		ArrayDeque<String> queue = new ArrayDeque<>(List.of(unit));
		while (!queue.isEmpty()) {
			String u = queue.poll();
			if (subtree.add(u)) queue.addAll(childrenOf.getOrDefault(u, List.of()));
		}
		if (target != null && subtree.contains(target)) throw new IllegalArgumentException("Không thể chuyển đơn vị vào chính nó hoặc đơn vị con của nó");

		Map<String, List<String>> headsOf = new HashMap<>();
		for (Record r : neo4j.read(HEADS, params)) headsOf.computeIfAbsent(r.get("unitId").asString(), k -> new ArrayList<>()).add(r.get("headId").asString());
		Set<String> moved = new HashSet<>();
		for (Record r : neo4j.read(MEMBERS, params)) if (subtree.contains(r.get("unitId").asString())) moved.add(r.get("employeeId").asString());

		List<String> oldChain = ancestors(parentOf.get(unit), parentOf), newChain = ancestors(target, parentOf);
		Map<String, String> oldHeads = headsVia(oldChain, headsOf), newHeads = headsVia(newChain, headsOf);
		Set<UUID> wanted = new HashSet<>();
		oldHeads.keySet().forEach(id -> wanted.add(UUID.fromString(id)));
		newHeads.keySet().forEach(id -> wanted.add(UUID.fromString(id)));
		Map<UUID, String> people = employees.summaries(wanted).stream().filter(s -> tenantId.equals(s.tenantId()))
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, EmployeeQuery.Summary::fullName, (a, b) -> a));
		List<ScopeChange> losing = change(oldHeads, newHeads, names, people), gaining = change(newHeads, oldHeads, names, people);
		String oldParent = parentOf.get(unit);
		return new Simulation(ref(unit, names), oldParent == null ? null : ref(oldParent, names), target == null ? null : ref(target, names),
				subtree.size(), moved.size(), losing, gaining);
	}

	/** Chuỗi tổ tiên bắt đầu từ {@code start} đi lên gốc; dừng khi gặp vòng lặp trong dữ liệu. */
	private static List<String> ancestors(String start, Map<String, String> parentOf) {
		List<String> chain = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (String u = start; u != null && seen.add(u); u = parentOf.get(u)) chain.add(u);
		return chain;
	}

	/** Trưởng → đơn vị gần nhất trong chuỗi mà họ đứng đầu. */
	private static Map<String, String> headsVia(List<String> chain, Map<String, List<String>> headsOf) {
		Map<String, String> via = new LinkedHashMap<>();
		for (String u : chain) for (String h : headsOf.getOrDefault(u, List.of())) via.putIfAbsent(h, u);
		return via;
	}

	private static List<ScopeChange> change(Map<String, String> from, Map<String, String> other, Map<String, String> names, Map<UUID, String> people) {
		List<ScopeChange> out = new ArrayList<>();
		from.forEach((head, via) -> {
			if (other.containsKey(head)) return;
			UUID id = UUID.fromString(head);
			out.add(new ScopeChange(id, people.get(id), ref(via, names)));
		});
		return out;
	}

	private static UnitRef ref(String id, Map<String, String> names) { return new UnitRef(UUID.fromString(id), names.get(id)); }
}
