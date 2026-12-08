package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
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
import vn.crewlink.platform.SettingService;
import vn.crewlink.roster.RosterSettings;
import vn.crewlink.roster.SwapCycleValidation;

/**
 * Gợi ý người thay ca và tìm chuỗi đổi ca vòng 2–4 người trên dữ liệu roster ở Postgres.
 * <p>
 * Topology vòng được liệt kê trong bộ nhớ từ các nguyện vọng đổi ca còn hiệu lực; kiểm tra ràng buộc từng người (kỹ năng, trùng ca,
 * nghỉ giữa ca, trần OT) dùng cùng một hàm {@link #feasible} cho mọi chuỗi. Người không còn ACTIVE bị loại ở bước cuối.
 */
@Service
class ShiftReplacementService {
	private final RosterGraphData data;
	private final DataScopeService scopes;
	private final SettingService settings;
	private final EmployeeQuery employees;
	ShiftReplacementService(RosterGraphData data, DataScopeService scopes, SettingService settings, EmployeeQuery employees) {
		this.data = data; this.scopes = scopes; this.settings = settings; this.employees = employees;
	}

	ReplacementSuggestion suggest(UUID tenantId, UUID slotId, UUID absentEmployeeId, int limit) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		if (limit < 1 || limit > 50) throw new IllegalArgumentException("limit phải trong 1..50");
		var info = data.slotInfo(tenantId, slotId);
		if (info == null) throw new NoSuchElementException("Không tìm thấy ô ca: " + slotId);
		LocalDate date = info.date();
		double slotHours = info.hours();
		int cap = settings.getTenantSetting(tenantId, RosterSettings.OT_MONTHLY_CAP_HOURS);
		int restHours = settings.getTenantSetting(tenantId, RosterSettings.MIN_REST_HOURS);
		List<ReplacementCandidate> candidates = new ArrayList<>();
		var rows = data.suggest(tenantId, slotId, absentEmployeeId, restHours * 3600L, cap, limit);
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(rows.stream().map(r -> UUID.fromString(r.id())).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));
		for (var r : rows) {
			EmployeeQuery.Summary person = people.get(UUID.fromString(r.id()));
			if (person == null) continue;
			candidates.add(new ReplacementCandidate(person.id(), person.code(), person.fullName(), r.ot(), r.otAfter(), r.score()));
		}
		return new ReplacementSuggestion(slotId, date, slotHours, cap, candidates);
	}

	List<SwapCycle> cycles(UUID tenantId, LocalDate from, LocalDate to, UUID employeeId, int maxLength, int limit) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		if (maxLength < 2 || maxLength > 4) throw new IllegalArgumentException("maxLength phải trong 2..4");
		if (limit < 1 || limit > 100) throw new IllegalArgumentException("limit phải trong 1..100");
		if (to.isBefore(from) || java.time.temporal.ChronoUnit.DAYS.between(from, to) > 62) throw new IllegalArgumentException("Khoảng ngày tối đa 63 ngày");
		int cap = settings.getTenantSetting(tenantId, RosterSettings.OT_MONTHLY_CAP_HOURS);
		long rest = settings.getTenantSetting(tenantId, RosterSettings.MIN_REST_HOURS) * 3600L;
		String only = employeeId == null ? "" : employeeId.toString();
		List<RosterGraphData.WantEdge> edges = data.wantEdges(tenantId, from, to);
		Map<String, List<RosterGraphData.WantEdge>> byWanter = new HashMap<>();
		for (var e : edges) byWanter.computeIfAbsent(e.wanter(), k -> new ArrayList<>()).add(e);

		List<SwapCycle> found = new ArrayList<>();
		for (int length = 2; length <= maxLength && found.size() < limit; length++) {
			List<List<String>> topology = new ArrayList<>(); // mỗi phần tử: members rồi gives nối tiếp
			enumerate(byWanter, length, only, topology, 500);
			if (topology.isEmpty()) continue;
			Set<String> slotIds = new HashSet<>(), employeeIds = new HashSet<>();
			for (List<String> t : topology) { employeeIds.addAll(t.subList(0, length)); slotIds.addAll(t.subList(length, 2 * length)); }
			Map<String, RosterGraphData.Slot> slots = data.slots(tenantId, slotIds);
			Map<String, RosterGraphData.Person> people = data.people(tenantId, employeeIds);
			Map<UUID, EmployeeQuery.Summary> names = employees.summaries(employeeIds.stream().map(UUID::fromString).collect(Collectors.toSet()))
					.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));
			for (List<String> t : topology) {
				List<String> members = t.subList(0, length), gives = t.subList(length, 2 * length);
				if (members.stream().anyMatch(id -> { var s = names.get(UUID.fromString(id)); return s == null || !"ACTIVE".equals(s.status()); })) continue;
				if (!feasible(members, gives, slots, people, cap, rest)) continue;
				List<SwapStep> steps = new ArrayList<>();
				for (int i = 0; i < members.size(); i++) {
					EmployeeQuery.Summary s = names.get(UUID.fromString(members.get(i)));
					steps.add(new SwapStep(s.id(), s.code(), s.fullName(), UUID.fromString(gives.get(i)), UUID.fromString(gives.get((i + 1) % gives.size()))));
				}
				found.add(new SwapCycle(members.size(), steps));
				if (found.size() == limit) break;
			}
		}
		return found;
	}

	/**
	 * Liệt kê vòng đúng {@code length} người: người i muốn ô ca do người i+1 giữ, người cuối muốn ô ca của người đầu. Người đầu có id nhỏ nhất
	 * để mỗi vòng chỉ xuất hiện một lần; người và ô ca không lặp. Kết quả: members rồi gives, trong đó gives[i] là ô ca người i đang giữ.
	 */
	private static void enumerate(Map<String, List<RosterGraphData.WantEdge>> byWanter, int length, String only, List<List<String>> out, int max) {
		for (String start : byWanter.keySet().stream().sorted().toList()) {
			if (out.size() >= max) return;
			dfs(byWanter, length, only, start, new ArrayList<>(List.of(start)), new ArrayList<>(), out, max);
		}
	}

	private static void dfs(Map<String, List<RosterGraphData.WantEdge>> byWanter, int length, String only, String start, List<String> members,
			List<String> wanted, List<List<String>> out, int max) {
		if (out.size() >= max) return;
		String current = members.getLast();
		for (var edge : byWanter.getOrDefault(current, List.of())) {
			if (wanted.contains(edge.slot())) continue;
			if (members.size() == length) {
				if (!edge.holder().equals(start)) continue;
				List<String> wantedAll = new ArrayList<>(wanted); wantedAll.add(edge.slot());
				if (!only.isEmpty() && !members.contains(only)) continue;
				List<String> row = new ArrayList<>(members);
				row.add(wantedAll.getLast()); row.addAll(wantedAll.subList(0, wantedAll.size() - 1)); // gives[0] = ô người cuối muốn; gives[i] = ô người i-1 muốn
				out.add(row);
				if (out.size() >= max) return;
			}
			else {
				String next = edge.holder();
				if (members.contains(next) || next.compareTo(start) < 0) continue;
				members.add(next); wanted.add(edge.slot());
				dfs(byWanter, length, only, start, members, wanted, out, max);
				members.removeLast(); wanted.removeLast();
			}
		}
	}

	SwapCycleValidation.Result validate(UUID tenantId, List<SwapCycleValidation.Step> requested) {
		if (requested.size() < 2 || requested.size() > 4) return new SwapCycleValidation.Result(false, List.of("Chu kỳ phải có 2 đến 4 người"));
		Set<String> slotIds = new HashSet<>(), employeeIds = new HashSet<>();
		List<String> members = new ArrayList<>(), gives = new ArrayList<>();
		for (var step : requested) {
			String employee = step.employeeId().toString(), give = step.givesSlotId().toString();
			if (!employeeIds.add(employee) || !slotIds.add(give)) return new SwapCycleValidation.Result(false, List.of("Nhân viên và ô ca phải là duy nhất"));
			slotIds.add(step.receivesSlotId().toString());
			members.add(employee); gives.add(give);
		}
		Map<String, RosterGraphData.Slot> rosterSlots = data.slots(tenantId, slotIds);
		Map<String, RosterGraphData.Person> people = data.people(tenantId, employeeIds);
		List<String> reasons = new ArrayList<>();
		for (int i = 0; i < requested.size(); i++) {
			var step = requested.get(i);
			String receive = step.receivesSlotId().toString();
			if (!receive.equals(requested.get((i + 1) % requested.size()).givesSlotId().toString()))
				reasons.add("Các ô ca không tạo thành vòng khép kín");
			RosterGraphData.Person person = people.get(step.employeeId().toString());
			RosterGraphData.Slot give = rosterSlots.get(step.givesSlotId().toString()), received = rosterSlots.get(receive);
			if (person == null || give == null || received == null) reasons.add("Không tìm thấy nhân viên hoặc ô ca trong công ty");
			else if (!person.rosterIds().contains(step.givesSlotId().toString())) reasons.add("Nhân viên không đang giữ ô ca được nhường");
		}
		if (reasons.isEmpty()) {
			int cap = settings.getTenantSetting(tenantId, RosterSettings.OT_MONTHLY_CAP_HOURS);
			long rest = settings.getTenantSetting(tenantId, RosterSettings.MIN_REST_HOURS) * 3600L;
			if (!feasible(members, gives, rosterSlots, people, cap, rest))
				reasons.add("Không đạt kỹ năng, thời gian nghỉ, không trùng ca hoặc trần OT");
		}
		return new SwapCycleValidation.Result(reasons.isEmpty(), List.copyOf(reasons));
	}

	/** Mỗi người nhận ô ca của người kế tiếp và trả ô ca của mình; kiểm tra bốn ràng buộc cho từng người. */
	static boolean feasible(List<String> members, List<String> gives, Map<String, RosterGraphData.Slot> slots, Map<String, RosterGraphData.Person> people, int capHours, long restSeconds) {
		for (int i = 0; i < members.size(); i++) {
			RosterGraphData.Person person = people.get(members.get(i));
			RosterGraphData.Slot give = slots.get(gives.get(i)), receive = slots.get(gives.get((i + 1) % gives.size()));
			if (person == null || give == null || receive == null) return false;
			for (var req : receive.requirements().entrySet())
				if (person.skills().getOrDefault(req.getKey(), 0) < req.getValue()) return false;
			for (int j = 0; j < person.roster().size(); j++) {
				if (person.rosterIds().get(j).equals(gives.get(i))) continue;
				long[] other = person.roster().get(j);
				if (other[0] < receive.endAt() + restSeconds && other[1] + restSeconds > receive.startAt()) return false;
			}
			YearMonth month = YearMonth.parse(receive.date().substring(0, 7));
			double otHours = person.otHoursByMonth().getOrDefault(month.toString(), 0.0);
			if (otHours + Math.max(0.0, receive.hours() - give.hours()) > capHours) return false;
		}
		return true;
	}
}
