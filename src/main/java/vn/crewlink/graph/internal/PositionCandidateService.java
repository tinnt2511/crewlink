package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.leave.LeaveKinds;
import vn.crewlink.leave.LeaveQuery;
import vn.crewlink.roster.RosterQuery;

/**
 * Gợi ý điều động vào một vị trí: nhân viên đang làm việc, chưa giữ vị trí đó, đạt mọi kỹ năng tối thiểu HR đã khai báo cho vị trí và không nghỉ phép
 * vắng mặt trong {@code leaveWithinDays} ngày kể từ ngày xét. Xếp theo tổng số cấp vượt yêu cầu, rồi người vào làm lâu nhất. Chưa tính trần làm thêm,
 * khoảng cách đơn vị hay nguyện vọng của nhân viên (hệ thống chưa lưu nguyện vọng điều động); đây là danh sách để HR cân nhắc, không tự điều động ai.
 */
@Service
class PositionCandidateService {
	static final int MAX_LIMIT = 50;

	record Requirement(UUID skillId, String skillCode, String skillName, int minLevel) {}
	record Candidate(UUID employeeId, String code, String fullName, int surplus, Map<UUID, Integer> levels) {}
	record Result(UUID positionId, String positionTitle, boolean requirementsConfigured, List<Requirement> requirements, List<Candidate> candidates) {}

	private final RosterQuery roster;
	private final EmployeeQuery employees;
	private final LeaveQuery leaves;
	private final DataScopeService scopes;
	PositionCandidateService(RosterQuery roster, EmployeeQuery employees, LeaveQuery leaves, DataScopeService scopes) { this.roster = roster; this.employees = employees; this.leaves = leaves; this.scopes = scopes; }

	Result candidates(UUID tenantId, UUID positionId, LocalDate date, int leaveWithinDays, int limit) {
		scopes.requireCompany(GraphPermissions.GRAPH_SCOPE_QUERY, tenantId);
		scopes.requireCompany(vn.crewlink.roster.RosterPermissions.ROSTER_READ, tenantId);
		if (leaveWithinDays < 0 || leaveWithinDays > 365) throw new IllegalArgumentException("Số ngày xét nghỉ phép phải từ 0 đến 365");
		if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("Số ứng viên phải từ 1 đến " + MAX_LIMIT);
		var position = employees.position(positionId).filter(p -> tenantId.equals(p.tenantId())).orElseThrow(() -> new NoSuchElementException("Không tìm thấy vị trí trong công ty"));
		List<RosterQuery.PositionRequirement> required = roster.positionRequirements(tenantId, positionId);
		List<Requirement> view = required.stream().map(r -> new Requirement(r.skillId(), r.skillCode(), r.skillName(), r.minLevel())).toList();
		if (required.isEmpty()) return new Result(positionId, position.title(), false, view, List.of());
		return new Result(positionId, position.title(), true, view, rank(tenantId, positionId, required, date, leaveWithinDays, limit));
	}

	private List<Candidate> rank(UUID tenantId, UUID positionId, List<RosterQuery.PositionRequirement> required, LocalDate date, int leaveWithinDays, int limit) {
		Map<UUID, Map<UUID, Integer>> levels = roster.skillLevels(tenantId);
		Set<UUID> holders = employees.positionHolders(positionId, date);
		Set<UUID> away = new HashSet<>();
		for (var l : leaves.approved(tenantId, null, date, date.plusDays(leaveWithinDays))) if (LeaveKinds.ABSENCE.contains(l.kind())) away.add(l.employeeId());
		Map<UUID, EmployeeQuery.Summary> active = employees.activeSummaries(tenantId).stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s, (a, b) -> a));
		List<Candidate> out = new ArrayList<>();
		for (var entry : levels.entrySet()) {
			UUID id = entry.getKey();
			var person = active.get(id);
			if (person == null || holders.contains(id) || away.contains(id)) continue;
			int surplus = 0;
			boolean ok = true;
			for (var r : required) {
				int have = entry.getValue().getOrDefault(r.skillId(), 0);
				if (have < r.minLevel()) { ok = false; break; }
				surplus += have - r.minLevel();
			}
			if (ok) out.add(new Candidate(id, person.code(), person.fullName(), surplus, Map.copyOf(entry.getValue())));
		}
		out.sort(Comparator.comparingInt(Candidate::surplus).reversed().thenComparing(c -> active.get(c.employeeId()).hiredAt(), Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Candidate::code));
		return out.subList(0, Math.min(limit, out.size()));
	}
}
