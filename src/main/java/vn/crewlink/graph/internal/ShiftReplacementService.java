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
import org.neo4j.driver.Record;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.platform.SettingService;
import vn.crewlink.roster.RosterSettings;
import vn.crewlink.roster.SwapCycleValidation;

/**
 * Gợi ý người thay ca và tìm chuỗi đổi ca vòng 2–4 người trên read model Neo4j.
 * <p>
 * Neo4j trả topology + dữ liệu ràng buộc; kiểm tra ràng buộc từng người (kỹ năng, trùng ca, nghỉ giữa ca, trần OT)
 * dùng cùng một hàm {@link #feasible} cho mọi chuỗi. Người không còn ACTIVE trong Postgres bị loại ở bước cuối vì
 * trạng thái nhân viên không nằm trong đồ thị.
 */
@Service
class ShiftReplacementService {
	private static final String SUGGEST = """
			MATCH (slot:ShiftSlot {id: $slotId, tenantId: $tenantId})-[:ON]->(line:Line)
			WITH slot, line, [(line)-[r:REQUIRES]->(s:Skill) | {skillId: s.id, min: r.minLevel}] AS reqs
			MATCH (e:Employee {tenantId: $tenantId})
			WHERE e.id <> $excludeId AND NOT (e)-[:ROSTERED]->(slot)
			  AND ALL(rq IN reqs WHERE EXISTS { MATCH (e)-[h:HAS_SKILL]->(:Skill {id: rq.skillId}) WHERE h.level >= rq.min })
			  AND NOT EXISTS { MATCH (e)-[:ROSTERED]->(o:ShiftSlot) WHERE o.startAt < slot.endAt + $restSeconds AND o.endAt + $restSeconds > slot.startAt }
			  AND coalesce(e[$otKey], 0.0) + slot.hours <= $capHours
			WITH e, slot, reqs, coalesce(e[$otKey], 0.0) AS ot,
			     reduce(score = 0, rq IN reqs | score + coalesce([(e)-[h:HAS_SKILL]->(:Skill {id: rq.skillId}) | h.level][0], 0)) AS score
			RETURN e.id AS id, ot, ot + slot.hours AS otAfter, score
			ORDER BY ot ASC, score DESC, id
			LIMIT $fetch
			""";
	private static final String SLOT_INFO = "MATCH (sl:ShiftSlot {id: $slotId, tenantId: $tenantId}) RETURN sl.date AS date, sl.hours AS hours";
	/** Topology vòng k người; người đầu có id nhỏ nhất để mỗi vòng chỉ xuất hiện một lần. {@code gives[i]} là ô ca người i đang giữ. */
	private static final String CYCLES_2 = """
			MATCH (a:Employee {tenantId: $tenantId})-[w1:WANTS_SWAP {active: true}]->(s2:ShiftSlot)<-[:ROSTERED]-(b:Employee)
			      -[w2:WANTS_SWAP {active: true}]->(s1:ShiftSlot)<-[:ROSTERED]-(a)
			WHERE a.id < b.id AND s1.date >= $from AND s1.date <= $to AND s2.date >= $from AND s2.date <= $to
			  AND ($employeeId = '' OR $employeeId IN [a.id, b.id])
			RETURN [a.id, b.id] AS members, [s1.id, s2.id] AS gives LIMIT $limit
			""";
	private static final String CYCLES_3 = """
			MATCH (a:Employee {tenantId: $tenantId})-[:WANTS_SWAP {active: true}]->(s2:ShiftSlot)<-[:ROSTERED]-(b:Employee)
			      -[:WANTS_SWAP {active: true}]->(s3:ShiftSlot)<-[:ROSTERED]-(c:Employee)
			      -[:WANTS_SWAP {active: true}]->(s1:ShiftSlot)<-[:ROSTERED]-(a)
			WHERE a.id < b.id AND a.id < c.id AND b <> c AND s1 <> s2 AND s2 <> s3 AND s1 <> s3
			  AND all(s IN [s1, s2, s3] WHERE s.date >= $from AND s.date <= $to)
			  AND ($employeeId = '' OR $employeeId IN [a.id, b.id, c.id])
			RETURN [a.id, b.id, c.id] AS members, [s1.id, s2.id, s3.id] AS gives LIMIT $limit
			""";
	private static final String CYCLES_4 = """
			MATCH (a:Employee {tenantId: $tenantId})-[:WANTS_SWAP {active: true}]->(s2:ShiftSlot)<-[:ROSTERED]-(b:Employee)
			      -[:WANTS_SWAP {active: true}]->(s3:ShiftSlot)<-[:ROSTERED]-(c:Employee)
			      -[:WANTS_SWAP {active: true}]->(s4:ShiftSlot)<-[:ROSTERED]-(d:Employee)
			      -[:WANTS_SWAP {active: true}]->(s1:ShiftSlot)<-[:ROSTERED]-(a)
			WHERE a.id < b.id AND a.id < c.id AND a.id < d.id AND b <> c AND b <> d AND c <> d
			  AND s1 <> s2 AND s1 <> s3 AND s1 <> s4 AND s2 <> s3 AND s2 <> s4 AND s3 <> s4
			  AND all(s IN [s1, s2, s3, s4] WHERE s.date >= $from AND s.date <= $to)
			  AND ($employeeId = '' OR $employeeId IN [a.id, b.id, c.id, d.id])
			RETURN [a.id, b.id, c.id, d.id] AS members, [s1.id, s2.id, s3.id, s4.id] AS gives LIMIT $limit
			""";
	private static final String SLOT_DATA = """
			UNWIND $ids AS id
			MATCH (sl:ShiftSlot {tenantId: $tenantId, id: id})-[:ON]->(l:Line)
			RETURN sl.id AS id, sl.startAt AS startAt, sl.endAt AS endAt, sl.hours AS hours, sl.date AS date,
			       [(l)-[r:REQUIRES]->(s:Skill) | [s.id, r.minLevel]] AS reqs
			""";
	private static final String EMPLOYEE_DATA = """
			UNWIND $ids AS id
			MATCH (e:Employee {tenantId: $tenantId, id: id})
			RETURN e.id AS id, properties(e) AS props,
			       [(e)-[h:HAS_SKILL]->(s:Skill) | [s.id, h.level]] AS skills,
			       [(e)-[:ROSTERED]->(o:ShiftSlot) | [o.id, o.startAt, o.endAt]] AS rostered
			""";

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	private final SettingService settings;
	private final EmployeeQuery employees;
	ShiftReplacementService(Neo4jReader neo4j, DataScopeService scopes, SettingService settings, EmployeeQuery employees) {
		this.neo4j = neo4j; this.scopes = scopes; this.settings = settings; this.employees = employees;
	}

	ReplacementSuggestion suggest(UUID tenantId, UUID slotId, UUID absentEmployeeId, int limit) {
		scopes.requireCompany(GraphPermissions.GRAPH_ROSTER_QUERY, tenantId);
		if (limit < 1 || limit > 50) throw new IllegalArgumentException("limit phải trong 1..50");
		var info = neo4j.read(SLOT_INFO, Map.of("slotId", slotId.toString(), "tenantId", tenantId.toString()));
		if (info.isEmpty()) throw new NoSuchElementException("Không tìm thấy ô ca trong đồ thị: " + slotId);
		LocalDate date = LocalDate.parse(info.getFirst().get("date").asString());
		double slotHours = info.getFirst().get("hours").asDouble();
		int cap = settings.getTenantSetting(tenantId, RosterSettings.OT_MONTHLY_CAP_HOURS);
		int restHours = settings.getTenantSetting(tenantId, RosterSettings.MIN_REST_HOURS);
		String otKey = RosterProjector.otKey(RosterProjector.monthKey(date.getYear(), date.getMonthValue()));
		Map<String, Object> params = new HashMap<>();
		params.put("slotId", slotId.toString()); params.put("tenantId", tenantId.toString());
		params.put("excludeId", absentEmployeeId == null ? "" : absentEmployeeId.toString());
		params.put("restSeconds", restHours * 3600L); params.put("otKey", otKey); params.put("capHours", (double) cap);
		params.put("fetch", (long) limit * 5);
		List<Record> rows = neo4j.read(SUGGEST, params);
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(rows.stream().map(r -> UUID.fromString(r.get("id").asString())).collect(Collectors.toSet()))
				.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));
		List<ReplacementCandidate> candidates = new ArrayList<>();
		for (Record r : rows) {
			EmployeeQuery.Summary person = people.get(UUID.fromString(r.get("id").asString()));
			if (person == null || !"ACTIVE".equals(person.status()) || !person.tenantId().equals(tenantId)) continue;
			candidates.add(new ReplacementCandidate(person.id(), person.code(), person.fullName(), r.get("ot").asDouble(),
					r.get("otAfter").asDouble(), r.get("score").asInt()));
			if (candidates.size() == limit) break;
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
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenantId.toString()); params.put("from", from.toString()); params.put("to", to.toString());
		params.put("employeeId", employeeId == null ? "" : employeeId.toString()); params.put("limit", 500L);

		List<SwapCycle> found = new ArrayList<>();
		for (int length = 2; length <= maxLength && found.size() < limit; length++) {
			List<Record> topology = neo4j.read(length == 2 ? CYCLES_2 : length == 3 ? CYCLES_3 : CYCLES_4, params);
			if (topology.isEmpty()) continue;
			Set<String> slotIds = new HashSet<>(), employeeIds = new HashSet<>();
			for (Record r : topology) { slotIds.addAll(strings(r.get("gives"))); employeeIds.addAll(strings(r.get("members"))); }
			Map<String, Slot> slots = new HashMap<>(); Map<String, Person> people = new HashMap<>();
			for (Record r : neo4j.read(SLOT_DATA, Map.of("tenantId", tenantId.toString(), "ids", new ArrayList<>(slotIds)))) slots.put(r.get("id").asString(), slot(r));
			for (Record r : neo4j.read(EMPLOYEE_DATA, Map.of("tenantId", tenantId.toString(), "ids", new ArrayList<>(employeeIds)))) people.put(r.get("id").asString(), person(r));
			Map<UUID, EmployeeQuery.Summary> names = employees.summaries(employeeIds.stream().map(UUID::fromString).collect(Collectors.toSet()))
					.stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, s -> s));
			for (Record r : topology) {
				List<String> members = strings(r.get("members")), gives = strings(r.get("gives"));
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
		Map<String, Slot> rosterSlots = new HashMap<>();
		for (Record r : neo4j.read(SLOT_DATA, Map.of("tenantId", tenantId.toString(), "ids", new ArrayList<>(slotIds))))
			rosterSlots.put(r.get("id").asString(), slot(r));
		Map<String, Person> people = new HashMap<>();
		for (Record r : neo4j.read(EMPLOYEE_DATA, Map.of("tenantId", tenantId.toString(), "ids", new ArrayList<>(employeeIds))))
			people.put(r.get("id").asString(), person(r));
		List<String> reasons = new ArrayList<>();
		for (int i = 0; i < requested.size(); i++) {
			var step = requested.get(i);
			String receive = step.receivesSlotId().toString();
			if (!receive.equals(requested.get((i + 1) % requested.size()).givesSlotId().toString()))
				reasons.add("Các ô ca không tạo thành vòng khép kín");
			Person person = people.get(step.employeeId().toString());
			Slot give = rosterSlots.get(step.givesSlotId().toString()), received = rosterSlots.get(receive);
			if (person == null || give == null || received == null) reasons.add("Dữ liệu nhân viên hoặc ô ca chưa có trên đồ thị");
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

	record Slot(long startAt, long endAt, double hours, String date, Map<String, Integer> requirements) {}
	record Person(Map<String, Integer> skills, List<long[]> roster, List<String> rosterIds, Map<String, Object> props) {}

	/** Mỗi người nhận ô ca của người kế tiếp và trả ô ca của mình; kiểm tra bốn ràng buộc cho từng người. */
	static boolean feasible(List<String> members, List<String> gives, Map<String, Slot> slots, Map<String, Person> people, int capHours, long restSeconds) {
		for (int i = 0; i < members.size(); i++) {
			Person person = people.get(members.get(i));
			Slot give = slots.get(gives.get(i)), receive = slots.get(gives.get((i + 1) % gives.size()));
			if (person == null || give == null || receive == null) return false;
			for (var req : receive.requirements().entrySet())
				if (person.skills().getOrDefault(req.getKey(), 0) < req.getValue()) return false;
			for (int j = 0; j < person.roster().size(); j++) {
				if (person.rosterIds().get(j).equals(gives.get(i))) continue;
				long[] other = person.roster().get(j);
				if (other[0] < receive.endAt() + restSeconds && other[1] + restSeconds > receive.startAt()) return false;
			}
			YearMonth month = YearMonth.parse(receive.date().substring(0, 7));
			Object ot = person.props().get(RosterProjector.otKey(RosterProjector.monthKey(month.getYear(), month.getMonthValue())));
			double otHours = ot instanceof Number n ? n.doubleValue() : 0.0;
			if (otHours + Math.max(0.0, receive.hours() - give.hours()) > capHours) return false;
		}
		return true;
	}

	private static List<String> strings(Value value) { return value.asList(Value::asString); }
	private static Slot slot(Record r) {
		Map<String, Integer> reqs = new HashMap<>();
		for (Object o : r.get("reqs").asList()) { List<?> pair = (List<?>) o; reqs.put((String) pair.get(0), ((Number) pair.get(1)).intValue()); }
		return new Slot(r.get("startAt").asLong(), r.get("endAt").asLong(), r.get("hours").asDouble(), r.get("date").asString(), reqs);
	}
	private static Person person(Record r) {
		Map<String, Integer> skills = new HashMap<>();
		for (Object o : r.get("skills").asList()) { List<?> pair = (List<?>) o; skills.put((String) pair.get(0), ((Number) pair.get(1)).intValue()); }
		List<long[]> roster = new ArrayList<>(); List<String> ids = new ArrayList<>();
		for (Object o : r.get("rostered").asList()) {
			List<?> t = (List<?>) o; ids.add((String) t.get(0)); roster.add(new long[] {((Number) t.get(1)).longValue(), ((Number) t.get(2)).longValue()});
		}
		return new Person(skills, roster, ids, r.get("props").asMap());
	}
}
