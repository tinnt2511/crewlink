package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.neo4j.driver.Record;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Chuỗi người duyệt động theo cây tổ chức tại một ngày: từ đơn vị người đề nghị đang thuộc (theo đơn vị nhận khi điều chuyển
 * tạm) đi lên các đơn vị cha, lấy trưởng đơn vị có hiệu lực tại ngày đó.
 * <ul>
 *   <li>Đơn vị không có trưởng thì bỏ qua và leo lên cấp cha kế tiếp.</li>
 *   <li>Người đề nghị không tự duyệt cho mình: nếu là trưởng thì bỏ qua cấp đó.</li>
 *   <li>Trưởng có ủy quyền đang hiệu lực thì người được ủy quyền duyệt thay; trưởng đang nghỉ mà không có người thay dùng được thì bị bỏ qua.</li>
 *   <li>Người được ủy quyền phải đang ACTIVE, không đang nghỉ và không phải người đề nghị; không thì quay về trưởng nếu trưởng không nghỉ.</li>
 *   <li>Một người chỉ xuất hiện một lần trong chuỗi (trưởng nhiều cấp liên tiếp không lặp). Nhân viên không còn ACTIVE bị loại.</li>
 * </ul>
 * Ngày hiệu lực của điều động, trưởng đơn vị và ủy quyền là khoảng nửa mở [from, to); kỳ nghỉ đóng [from, to].
 * Cây tổ chức đi theo đúng ngày: mỗi cạnh PARENT_OF/MANAGES chỉ có hiệu lực trong khoảng của phiên bản đơn vị tương ứng.
 */
@Service
class ApproverChainService {
	private static final int MAX_DEPTH = 12;
	private static final String UNIT_AT = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})-[a:ASSIGNED_TO]->(u:OrgUnit)
			WHERE coalesce(a.canceled, false) = false AND a.effectiveFrom <= $date AND (a.effectiveTo IS NULL OR a.effectiveTo > $date)
			RETURN u.id AS id, u.name AS name ORDER BY a.effectiveFrom DESC LIMIT 1
			""";
	private static final String ANCESTORS = """
			MATCH (u:OrgUnit {tenantId: $tenantId, id: $unitId})
			MATCH path = (anc:OrgUnit)-[:PARENT_OF*0..12]->(u)
			WHERE all(r IN relationships(path) WHERE r.effectiveFrom <= $date AND (r.effectiveTo IS NULL OR r.effectiveTo > $date))
			WITH anc, length(path) AS level
			RETURN level, anc.id AS unitId, anc.name AS unitName,
			       [(m:Employee)-[mg:MANAGES]->(anc) WHERE mg.effectiveFrom <= $date AND (mg.effectiveTo IS NULL OR mg.effectiveTo > $date) | m.id] AS managers
			ORDER BY level
			""";
	private static final String STATE = """
			UNWIND $ids AS id
			MATCH (m:Employee {tenantId: $tenantId, id: id})
			RETURN id,
			       EXISTS { MATCH (m)-[:ON_LEAVE {active: true}]->(p:LeavePeriod) WHERE p.from <= $date AND p.to >= $date } AS onLeave,
			       [(m)-[dg:DELEGATES_TO]->(x:Employee) WHERE dg.active = true AND dg.effectiveFrom <= $date
			          AND (dg.effectiveTo IS NULL OR dg.effectiveTo > $date) | [x.id, dg.delegationId]] AS delegates
			""";

	private record State(boolean onLeave, List<List<String>> delegates) {}

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	ApproverChainService(Neo4jReader neo4j, DataScopeService scopes, EmployeeQuery employees) {
		this.neo4j = neo4j; this.scopes = scopes; this.employees = employees;
	}

	ApproverChain chain(UUID tenantId, UUID employeeId, LocalDate date, int levels) {
		scopes.requireCompany(GraphPermissions.GRAPH_APPROVER_QUERY, tenantId);
		return resolve(tenantId, employeeId, date, levels);
	}

	/** Như {@link #chain} nhưng không kiểm quyền người gọi; dành cho module nội bộ đã tự kiểm quyền (workflow). */
	ApproverChain resolve(UUID tenantId, UUID employeeId, LocalDate date, int levels) {
		if (levels < 1 || levels > 10) throw new IllegalArgumentException("levels phải trong 1..10");
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		String tenant = tenantId.toString(), who = employeeId.toString(), day = date.toString();
		List<Record> unit = neo4j.read(UNIT_AT, Map.of("tenantId", tenant, "employeeId", who, "date", day));
		if (unit.isEmpty()) throw new NoSuchElementException("Nhân viên chưa thuộc đơn vị nào tại ngày " + date);
		String unitId = unit.getFirst().get("id").asString();
		String unitName = unit.getFirst().get("name").asString(null);

		List<Record> rows = neo4j.read(ANCESTORS, Map.of("tenantId", tenant, "unitId", unitId, "date", day));
		Set<String> managerIds = new LinkedHashSet<>();
		for (Record r : rows) managerIds.addAll(strings(r, "managers"));
		managerIds.remove(who);
		Map<String, State> states = state(tenant, day, managerIds);
		Set<String> delegateIds = new LinkedHashSet<>();
		states.values().forEach(s -> s.delegates().forEach(d -> delegateIds.add(d.get(0))));
		Map<String, State> delegateStates = state(tenant, day, delegateIds);
		Set<String> everyone = new HashSet<>(managerIds); everyone.addAll(delegateIds);
		Set<String> active = employees.summaries(everyone.stream().map(UUID::fromString).collect(Collectors.toSet())).stream()
				.filter(s -> s.tenantId().equals(tenantId) && "ACTIVE".equals(s.status())).map(s -> s.id().toString()).collect(Collectors.toSet());
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(everyone.stream().map(UUID::fromString).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));

		List<ApproverStep> steps = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		outer:
		for (Record r : rows) {
			List<String> managers = new ArrayList<>(strings(r, "managers"));
			managers.sort(String::compareTo);
			for (String manager : managers) {
				if (manager.equals(who) || !active.contains(manager)) continue;
				State s = states.get(manager);
				String approver = null, delegation = null;
				for (List<String> d : sortedDelegates(s)) {
					State ds = delegateStates.get(d.get(0));
					if (!d.get(0).equals(who) && active.contains(d.get(0)) && ds != null && !ds.onLeave()) { approver = d.get(0); delegation = d.get(1); break; }
				}
				if (approver == null) {
					if (s != null && s.onLeave()) continue; // nghỉ mà không có người thay dùng được
					approver = manager;
				}
				if (!seen.add(approver)) continue;
				EmployeeQuery.Summary person = people.get(UUID.fromString(approver));
				steps.add(new ApproverStep(r.get("level").asInt(), UUID.fromString(r.get("unitId").asString()), r.get("unitName").asString(null),
						person.id(), person.code(), person.fullName(), UUID.fromString(manager), !approver.equals(manager),
						delegation == null ? null : UUID.fromString(delegation)));
				if (steps.size() == levels) break outer;
			}
		}
		return new ApproverChain(employeeId, date, UUID.fromString(unitId), unitName, steps);
	}

	private static List<List<String>> sortedDelegates(State s) {
		if (s == null) return List.of();
		List<List<String>> sorted = new ArrayList<>(s.delegates());
		sorted.sort((a, b) -> a.get(1).compareTo(b.get(1)));
		return sorted;
	}

	private Map<String, State> state(String tenant, String day, Collection<String> ids) {
		Map<String, State> result = new HashMap<>();
		if (ids.isEmpty()) return result;
		for (Record r : neo4j.read(STATE, Map.of("tenantId", tenant, "date", day, "ids", new ArrayList<>(ids)))) {
			List<List<String>> delegates = new ArrayList<>();
			for (Object o : r.get("delegates").asList()) { List<?> pair = (List<?>) o; delegates.add(List.of((String) pair.get(0), (String) pair.get(1))); }
			result.put(r.get("id").asString(), new State(r.get("onLeave").asBoolean(), delegates));
		}
		return result;
	}

	private static List<String> strings(Record r, String key) { return r.get(key).asList(v -> v.asString()); }
}
