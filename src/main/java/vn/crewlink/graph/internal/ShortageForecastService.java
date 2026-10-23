package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
 * Dự báo thiếu người theo ca: với mỗi ô ca đã đặt số người tối thiểu, trừ những người được xếp nhưng có nghỉ phép đã duyệt (vắng cả ngày)
 * hoặc không còn ACTIVE vào đúng ngày của ô ca. Chỉ dùng dữ liệu gốc Postgres nên không phụ thuộc độ trễ của Neo4j; nằm ở module graph vì là
 * nơi duy nhất được phép ghép dữ liệu roster và nghỉ phép.
 */
@Service
class ShortageForecastService {
	record Shortage(UUID slotId, UUID lineId, String lineName, LocalDate workDate, java.time.Instant startAt, java.time.Instant endAt,
			int minMembers, int assigned, int available, int missing, List<Absent> absent) {}
	record Absent(UUID employeeId, String code, String fullName, String reason) {}

	private final RosterQuery roster;
	private final LeaveQuery leaves;
	private final EmployeeQuery employees;
	private final DataScopeService scopes;
	ShortageForecastService(RosterQuery roster, LeaveQuery leaves, EmployeeQuery employees, DataScopeService scopes) {
		this.roster = roster; this.leaves = leaves; this.employees = employees; this.scopes = scopes;
	}

	List<Shortage> forecast(UUID tenantId, LocalDate from, LocalDate to) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 62) throw new IllegalArgumentException("Khoảng ngày tối đa 63 ngày");
		var slots = roster.staffing(tenantId, from, to);
		if (slots.isEmpty()) return List.of();
		Map<UUID, List<LeaveQuery.Approved>> absences = new HashMap<>();
		for (var leave : leaves.approved(tenantId, null, from, to))
			if (LeaveKinds.ABSENCE.contains(leave.kind())) absences.computeIfAbsent(leave.employeeId(), k -> new ArrayList<>()).add(leave);
		Set<UUID> assignedIds = slots.stream().flatMap(s -> s.members().stream()).collect(Collectors.toSet());
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(assignedIds).stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s, (a, b) -> a));

		List<Shortage> result = new ArrayList<>();
		for (var slot : slots) {
			List<Absent> absent = new ArrayList<>();
			for (UUID member : slot.members()) {
				var person = people.get(member);
				boolean inactive = person == null || !"ACTIVE".equals(person.status());
				boolean onLeave = absences.getOrDefault(member, List.of()).stream().anyMatch(l -> !slot.workDate().isBefore(l.startDate()) && !slot.workDate().isAfter(l.endDate()));
				if (inactive || onLeave) absent.add(new Absent(member, person == null ? null : person.code(), person == null ? null : person.fullName(), inactive ? "INACTIVE" : "ON_LEAVE"));
			}
			int assigned = slot.members().size(), available = assigned - absent.size(), missing = Math.max(0, slot.minMembers() - available);
			if (missing > 0) result.add(new Shortage(slot.slotId(), slot.lineId(), slot.lineName(), slot.workDate(), slot.startAt(), slot.endAt(),
					slot.minMembers(), assigned, available, missing, List.copyOf(absent)));
		}
		return result;
	}
}
