package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/**
 * Rủi ro kế nhiệm: đơn vị không có trưởng, trưởng không còn ACTIVE, hoặc trưởng sắp vắng (nghỉ phép đã duyệt) trong {@code leaveWithinDays} ngày tới,
 * kèm người có thể kế nhiệm. Ứng viên: trưởng các đơn vị con trực tiếp trước (đã có kinh nghiệm quản lý), rồi thành viên của đơn vị theo ngày vào làm
 * cũ nhất trước. Hệ thống không lưu cấp bậc hay ngày nghỉ việc dự kiến nên đây là gợi ý để HR cân nhắc, không thay cho quyết định bổ nhiệm.
 */
@Service
class SuccessionService {
	static final int MAX_CANDIDATES = 5;
	record Candidate(UUID employeeId, String code, String fullName, String source) {}
	record SuccessionRisk(UUID orgUnitId, String orgUnitCode, String orgUnitName, String reason, UUID headEmployeeId, String headName,
			LocalDate leaveFrom, LocalDate leaveTo, List<Candidate> candidates) {}

	private final OrgTreeData tree;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	SuccessionService(OrgTreeData tree, DataScopeService scopes, EmployeeQuery employees) { this.tree = tree; this.scopes = scopes; this.employees = employees; }

	List<SuccessionRisk> report(UUID tenantId, LocalDate date, int leaveWithinDays) {
		scopes.requireCompany(GraphPermissions.GRAPH_SCOPE_QUERY, tenantId);
		if (leaveWithinDays < 0 || leaveWithinDays > 365) throw new IllegalArgumentException("Số ngày xét nghỉ phép phải từ 0 đến 365");
		Map<String, String[]> units = new LinkedHashMap<>();
		for (var u : tree.units(tenantId, date)) units.put(u.id(), new String[] { u.code(), u.name() });
		Map<String, String> headOf = new HashMap<>();
		for (var r : tree.heads(tenantId, date)) headOf.putIfAbsent(r.a(), r.b());
		Map<String, List<String>> membersOf = new HashMap<>(), childrenOf = new HashMap<>();
		for (var r : tree.members(tenantId, date)) membersOf.computeIfAbsent(r.a(), k -> new ArrayList<>()).add(r.b());
		for (var r : tree.parents(tenantId, date)) childrenOf.computeIfAbsent(r.a(), k -> new ArrayList<>()).add(r.b());
		Map<String, LocalDate[]> leaveOf = new HashMap<>();
		for (var l : tree.absences(tenantId, date, date.plusDays(leaveWithinDays)))
			leaveOf.merge(l.employeeId(), new LocalDate[] { l.from(), l.to() }, (a, b) -> a[0].isBefore(b[0]) ? a : b);

		Set<UUID> wanted = new HashSet<>();
		headOf.values().forEach(id -> wanted.add(UUID.fromString(id)));
		membersOf.values().forEach(list -> list.forEach(id -> wanted.add(UUID.fromString(id))));
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(wanted).stream()
				.filter(s -> tenantId.equals(s.tenantId())).collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s, (a, b) -> a));
		java.util.function.Predicate<String> active = id -> { var s = people.get(UUID.fromString(id)); return s != null && "ACTIVE".equals(s.status()); };

		List<SuccessionRisk> result = new ArrayList<>();
		for (var unit : units.entrySet()) {
			String unitId = unit.getKey(), headId = headOf.get(unitId);
			String reason = null; UUID head = null; String headName = null; LocalDate[] leave = null;
			if (headId == null) {
				// Đơn vị rỗng hoàn toàn (không thành viên, không đơn vị con) không phải rủi ro kế nhiệm.
				if (membersOf.getOrDefault(unitId, List.of()).isEmpty() && childrenOf.getOrDefault(unitId, List.of()).isEmpty()) continue;
				reason = "NO_HEAD";
			} else {
				head = UUID.fromString(headId);
				var summary = people.get(head);
				headName = summary == null ? null : summary.fullName();
				if (!active.test(headId)) reason = "HEAD_INACTIVE";
				else if ((leave = leaveOf.get(headId)) != null) reason = "HEAD_ON_LEAVE";
			}
			if (reason == null) continue;
			List<Candidate> candidates = new ArrayList<>();
			Set<String> seen = new HashSet<>();
			if (headId != null) seen.add(headId);
			for (String child : childrenOf.getOrDefault(unitId, List.of())) {
				String childHead = headOf.get(child);
				if (childHead != null && active.test(childHead) && seen.add(childHead)) candidates.add(candidate(people.get(UUID.fromString(childHead)), "CHILD_UNIT_HEAD"));
			}
			membersOf.getOrDefault(unitId, List.of()).stream().filter(id -> !seen.contains(id) && active.test(id))
					.map(id -> people.get(UUID.fromString(id)))
					.sorted(Comparator.comparing(EmployeeQuery.Summary::hiredAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(EmployeeQuery.Summary::code))
					.forEach(s -> { if (candidates.size() < MAX_CANDIDATES && seen.add(s.id().toString())) candidates.add(candidate(s, "MEMBER")); });
			result.add(new SuccessionRisk(UUID.fromString(unitId), unit.getValue()[0], unit.getValue()[1], reason, head, headName,
					leave == null ? null : leave[0], leave == null ? null : leave[1], List.copyOf(candidates.subList(0, Math.min(MAX_CANDIDATES, candidates.size())))));
		}
		result.sort(Comparator.comparingInt((SuccessionRisk r) -> "NO_HEAD".equals(r.reason()) ? 0 : "HEAD_INACTIVE".equals(r.reason()) ? 1 : 2).thenComparing(r -> r.orgUnitName() == null ? "" : r.orgUnitName()));
		return result;
	}

	private static Candidate candidate(EmployeeQuery.Summary s, String source) { return new Candidate(s.id(), s.code(), s.fullName(), source); }
}
