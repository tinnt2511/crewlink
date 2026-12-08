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
import java.sql.Date;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.crewlink.leave.LeaveKinds;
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
			SELECT a.org_unit_id AS id,
			       (SELECT v.name FROM org_unit_versions v WHERE v.org_unit_id = a.org_unit_id
			         ORDER BY (v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)) DESC, v.effective_from DESC LIMIT 1) AS name
			  FROM employee_assignments a JOIN employees e ON e.id = a.employee_id AND e.tenant_id = :tenantId
			 WHERE a.employee_id = :employeeId AND a.status = 'ACTIVE'
			   AND a.effective_from <= :date AND (a.effective_to IS NULL OR a.effective_to > :date)
			 ORDER BY a.effective_from DESC LIMIT 1
			""";
	/** Đi lên bằng phiên bản đơn vị có hiệu lực tại ngày; mỗi cấp kèm trưởng đơn vị của phiên bản đó. */
	private static final String ANCESTORS = """
			WITH RECURSIVE up (level, unit_id) AS (
			    SELECT 0, CAST(:unitId AS uuid)
			    UNION ALL
			    SELECT up.level + 1, v.parent_id
			      FROM up JOIN org_unit_versions v ON v.org_unit_id = up.unit_id
			       AND v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)
			     WHERE v.parent_id IS NOT NULL AND up.level < 12
			)
			SELECT up.level, up.unit_id, v.name AS unit_name, v.head_employee_id AS manager
			  FROM up LEFT JOIN org_unit_versions v ON v.org_unit_id = up.unit_id
			   AND v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)
			 ORDER BY up.level
			""";
	private static final String ON_LEAVE = """
			SELECT DISTINCT employee_id FROM leave_requests
			 WHERE tenant_id = :tenantId AND employee_id IN (:ids) AND status = 'APPROVED' AND kind IN (:kinds)
			   AND start_date <= :date AND end_date >= :date
			""";
	private static final String DELEGATES = """
			SELECT p.employee_id AS principal, d.employee_id AS delegate, g.id AS delegation
			  FROM approval_delegations g
			  JOIN users p ON p.id = g.principal_user_id JOIN users d ON d.id = g.delegate_user_id
			 WHERE g.tenant_id = :tenantId AND p.employee_id IN (:ids) AND d.employee_id IS NOT NULL AND g.revoked_at IS NULL
			   AND g.effective_from <= :date AND (g.effective_to IS NULL OR g.effective_to > :date)
			""";

	private record State(boolean onLeave, List<List<String>> delegates) {}
	private record Level(int level, String unitId, String unitName, List<String> managers) {}

	private final JdbcClient jdbc;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	ApproverChainService(JdbcClient jdbc, DataScopeService scopes, EmployeeQuery employees) {
		this.jdbc = jdbc; this.scopes = scopes; this.employees = employees;
	}

	ApproverChain chain(UUID tenantId, UUID employeeId, LocalDate date, int levels) {
		scopes.requireCompany(GraphPermissions.GRAPH_APPROVER_QUERY, tenantId);
		return resolve(tenantId, employeeId, date, levels);
	}

	/** Như {@link #chain} nhưng không kiểm quyền người gọi; dành cho module nội bộ đã tự kiểm quyền (workflow). */
	ApproverChain resolve(UUID tenantId, UUID employeeId, LocalDate date, int levels) {
		if (levels < 1 || levels > 10) throw new IllegalArgumentException("levels phải trong 1..10");
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		String who = employeeId.toString();
		Date day = Date.valueOf(date);
		List<String[]> unit = jdbc.sql(UNIT_AT).param("tenantId", tenantId).param("employeeId", employeeId).param("date", day)
				.query((rs, i) -> new String[] { rs.getString("id"), rs.getString("name") }).list();
		if (unit.isEmpty()) throw new NoSuchElementException("Nhân viên chưa thuộc đơn vị nào tại ngày " + date);
		String unitId = unit.getFirst()[0];
		String unitName = unit.getFirst()[1];

		List<Level> rows = jdbc.sql(ANCESTORS).param("unitId", unitId).param("date", day)
				.query((rs, i) -> new Level(rs.getInt("level"), rs.getString("unit_id"), rs.getString("unit_name"),
						rs.getString("manager") == null ? List.<String>of() : List.of(rs.getString("manager")))).list();
		Set<String> managerIds = new LinkedHashSet<>();
		for (Level r : rows) managerIds.addAll(r.managers());
		managerIds.remove(who);
		Map<String, State> states = state(tenantId, day, managerIds);
		Set<String> delegateIds = new LinkedHashSet<>();
		states.values().forEach(s -> s.delegates().forEach(d -> delegateIds.add(d.get(0))));
		Map<String, State> delegateStates = state(tenantId, day, delegateIds);
		Set<String> everyone = new HashSet<>(managerIds); everyone.addAll(delegateIds);
		Set<String> active = employees.summaries(everyone.stream().map(UUID::fromString).collect(Collectors.toSet())).stream()
				.filter(s -> s.tenantId().equals(tenantId) && "ACTIVE".equals(s.status())).map(s -> s.id().toString()).collect(Collectors.toSet());
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(everyone.stream().map(UUID::fromString).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));

		List<ApproverStep> steps = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		outer:
		for (Level r : rows) {
			List<String> managers = new ArrayList<>(r.managers());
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
				steps.add(new ApproverStep(r.level(), UUID.fromString(r.unitId()), r.unitName(),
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

	private Map<String, State> state(UUID tenantId, Date day, Collection<String> ids) {
		Map<String, State> result = new HashMap<>();
		if (ids.isEmpty()) return result;
		List<UUID> uuids = ids.stream().map(UUID::fromString).toList();
		Set<String> onLeave = new HashSet<>(jdbc.sql(ON_LEAVE).param("tenantId", tenantId).param("ids", uuids).param("kinds", LeaveKinds.ABSENCE).param("date", day)
				.query((rs, i) -> rs.getString(1)).list());
		Map<String, List<List<String>>> delegates = new HashMap<>();
		jdbc.sql(DELEGATES).param("tenantId", tenantId).param("ids", uuids).param("date", day)
				.query((rs, i) -> new String[] { rs.getString("principal"), rs.getString("delegate"), rs.getString("delegation") }).list()
				.forEach(r -> delegates.computeIfAbsent(r[0], k -> new ArrayList<>()).add(List.of(r[1], r[2])));
		for (String id : ids) result.put(id, new State(onLeave.contains(id), delegates.getOrDefault(id, List.of())));
		return result;
	}
}
