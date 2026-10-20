package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.OvertimeMonthChanged;
import vn.crewlink.roster.EmployeeSkillsChanged;
import vn.crewlink.roster.LineChanged;
import vn.crewlink.roster.RosterQuery;
import vn.crewlink.roster.ShiftSlotChanged;
import vn.crewlink.roster.SkillChanged;
import vn.crewlink.roster.SwapWantChanged;

/**
 * Chiếu dữ liệu kỹ năng/dây chuyền/ca/nguyện vọng đổi ca/OT sang Neo4j.
 * <p>
 * Mọi thay đổi idempotent và chống event đến sai thứ tự bằng {@code at} (epoch nano của {@code occurredAt}) lưu trên
 * node: event cũ hơn trạng thái đã có bị bỏ qua. Event mang trọn tập con (kỹ năng, yêu cầu, thành viên ca) nên
 * consumer thay thế cả tập cạnh thay vì cộng dồn — gửi lại cùng event không tạo node/cạnh trùng. Node tham chiếu
 * chưa có (event khác loại đến trước) được MERGE sẵn dạng placeholder rồi điền khi event của nó đến.
 */
@Component
class RosterProjector {
	private static final String SKILL = """
			MERGE (s:Skill {tenantId: $tenantId, id: $id})
			WITH s WHERE coalesce(s.at, -1) <= $at
			SET s.code = $code, s.name = $name, s.at = $at
			""";
	private static final String LINE = """
			MERGE (l:Line {tenantId: $tenantId, id: $id})
			WITH l WHERE coalesce(l.at, -1) <= $at
			SET l.code = $code, l.name = $name, l.at = $at
			WITH l
			OPTIONAL MATCH (l)-[old:REQUIRES]->() DELETE old
			WITH DISTINCT l
			UNWIND $requirements AS req
			MERGE (s:Skill {tenantId: $tenantId, id: req.skillId})
			MERGE (l)-[r:REQUIRES]->(s)
			SET r.minLevel = req.minLevel
			""";
	private static final String EMPLOYEE_SKILLS = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			WITH e WHERE coalesce(e.skillsAt, -1) <= $at
			SET e.skillsAt = $at
			WITH e
			OPTIONAL MATCH (e)-[old:HAS_SKILL]->() DELETE old
			WITH DISTINCT e
			UNWIND $levels AS lv
			MERGE (s:Skill {tenantId: $tenantId, id: lv.skillId})
			MERGE (e)-[r:HAS_SKILL]->(s)
			SET r.level = lv.level
			""";
	private static final String SLOT = """
			MERGE (sl:ShiftSlot {tenantId: $tenantId, id: $id})
			WITH sl WHERE coalesce(sl.at, -1) <= $at
			SET sl.date = $date, sl.startAt = $startAt, sl.endAt = $endAt,
			    sl.hours = $hours, sl.at = $at
			WITH sl
			OPTIONAL MATCH (sl)-[oldOn:ON]->() DELETE oldOn
			WITH DISTINCT sl
			OPTIONAL MATCH (:Employee)-[oldR:ROSTERED]->(sl) DELETE oldR
			WITH DISTINCT sl
			MERGE (l:Line {tenantId: $tenantId, id: $lineId})
			MERGE (sl)-[:ON]->(l)
			WITH sl
			UNWIND $memberIds AS memberId
			MERGE (e:Employee {tenantId: $tenantId, id: memberId})
			MERGE (e)-[r:ROSTERED]->(sl)
			SET r.date = $date
			""";
	private static final String SWAP_WANT = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (sl:ShiftSlot {tenantId: $tenantId, id: $slotId})
			MERGE (e)-[w:WANTS_SWAP]->(sl)
			WITH w WHERE coalesce(w.at, -1) <= $at
			SET w.date = $date, w.active = $active, w.at = $at
			""";
	private static final String OVERTIME = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			WITH e WHERE coalesce(e[$atKey], -1) <= $at
			SET e[$hoursKey] = $hours, e[$atKey] = $at
			SET e.otMonth = CASE WHEN coalesce(e.otMonth, '') <= $monthKey THEN $monthKey ELSE e.otMonth END
			SET e.otHoursMonth = CASE WHEN e.otMonth = $monthKey THEN $hours ELSE e.otHoursMonth END
			""";
	/** Xóa node/cạnh tenant không còn trong Postgres sau khi áp snapshot (dấu {@code at} cũ hơn snapshot). */
	private static final String PRUNE_NODES = """
			MATCH (n) WHERE (n:Skill OR n:Line OR n:ShiftSlot) AND n.tenantId = $tenantId AND n.at IS NOT NULL AND n.at < $snapshotAt
			DETACH DELETE n
			""";
	private static final String PRUNE_WANTS = "MATCH (a:Employee {tenantId: $tenantId})-[w:WANTS_SWAP]->() WHERE coalesce(w.at, -1) < $snapshotAt DELETE w";

	private final Driver driver;
	RosterProjector(Driver driver) { this.driver = driver; }

	static long nanos(Instant instant) { return GraphKeys.nanos(instant); }
	static String monthKey(int year, int month) { return String.format("%04d-%02d", year, month); }
	/** Tên thuộc tính OT theo tháng, vd {@code otHours_2026_10}; tính từ {@code YYYY-MM}. */
	static String otKey(String monthKey) { return "otHours_" + monthKey.replace('-', '_'); }
	static String otAtKey(String monthKey) { return "otAt_" + monthKey.replace('-', '_'); }

	@ApplicationModuleListener
	void on(SkillChanged event) { write(tx -> apply(tx, event)); }
	@ApplicationModuleListener
	void on(LineChanged event) { write(tx -> apply(tx, event)); }
	@ApplicationModuleListener
	void on(EmployeeSkillsChanged event) { write(tx -> apply(tx, event)); }
	@ApplicationModuleListener
	void on(ShiftSlotChanged event) { write(tx -> apply(tx, event)); }
	@ApplicationModuleListener
	void on(SwapWantChanged event) { write(tx -> apply(tx, event)); }
	@ApplicationModuleListener
	void on(OvertimeMonthChanged event) { write(tx -> apply(tx, event)); }

	/** Áp lại toàn bộ snapshot Postgres rồi dọn phần dư; trả về thời điểm snapshot. Dùng cho đối soát đêm. */
	void rebuild(UUID tenantId, RosterQuery.Snapshot snapshot, Instant snapshotTime) {
		long snapshotAt = nanos(snapshotTime);
		for (SkillChanged e : snapshot.skills()) write(tx -> apply(tx, e));
		for (LineChanged e : snapshot.lines()) write(tx -> apply(tx, e));
		for (EmployeeSkillsChanged e : snapshot.profiles()) write(tx -> apply(tx, e));
		for (ShiftSlotChanged e : snapshot.slots()) write(tx -> apply(tx, e));
		for (SwapWantChanged e : snapshot.wants()) write(tx -> apply(tx, e));
		write(tx -> { tx.run(PRUNE_NODES, Map.of("tenantId", tenantId.toString(), "snapshotAt", snapshotAt)); tx.run(PRUNE_WANTS, Map.of("tenantId", tenantId.toString(), "snapshotAt", snapshotAt)); });
	}

	private void write(java.util.function.Consumer<org.neo4j.driver.TransactionContext> work) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(work);
		}
	}

	private static void apply(org.neo4j.driver.TransactionContext tx, SkillChanged e) {
		tx.run(SKILL, Map.of("id", e.skillId().toString(), "tenantId", e.tenantId().toString(), "code", e.code(),
				"name", e.name(), "at", nanos(e.occurredAt())));
	}
	private static void apply(org.neo4j.driver.TransactionContext tx, LineChanged e) {
		List<Map<String, Object>> requirements = new ArrayList<>();
		for (LineChanged.Requirement r : e.requirements()) requirements.add(Map.of("skillId", r.skillId().toString(), "minLevel", r.minLevel()));
		tx.run(LINE, Map.of("id", e.lineId().toString(), "tenantId", e.tenantId().toString(), "code", e.code(),
				"name", e.name(), "requirements", requirements, "at", nanos(e.occurredAt())));
	}
	private static void apply(org.neo4j.driver.TransactionContext tx, EmployeeSkillsChanged e) {
		GraphKeys.adopt(tx, "Employee", e.employeeId().toString(), e.tenantId().toString());
		List<Map<String, Object>> levels = new ArrayList<>();
		e.levels().forEach((skill, level) -> levels.add(Map.of("skillId", skill.toString(), "level", level)));
		tx.run(EMPLOYEE_SKILLS, Map.of("employeeId", e.employeeId().toString(), "tenantId", e.tenantId().toString(),
				"levels", levels, "at", nanos(e.occurredAt())));
		GraphKeys.touchEmployees(tx, e.tenantId().toString(), List.of(e.employeeId().toString()), nanos(e.occurredAt()));
	}
	private static void apply(org.neo4j.driver.TransactionContext tx, ShiftSlotChanged e) {
		for (java.util.UUID member : e.memberIds()) GraphKeys.adopt(tx, "Employee", member.toString(), e.tenantId().toString());
		tx.run(SLOT, Map.of("id", e.slotId().toString(), "tenantId", e.tenantId().toString(), "date", e.workDate().toString(),
				"startAt", e.startAt().getEpochSecond(), "endAt", e.endAt().getEpochSecond(),
				"hours", (e.endAt().getEpochSecond() - e.startAt().getEpochSecond()) / 3600.0,
				"lineId", e.lineId().toString(), "memberIds", e.memberIds().stream().map(java.util.UUID::toString).toList(),
				"at", nanos(e.occurredAt())));
		GraphKeys.touchEmployees(tx, e.tenantId().toString(), e.memberIds().stream().map(java.util.UUID::toString).toList(), nanos(e.occurredAt()));
	}
	private static void apply(org.neo4j.driver.TransactionContext tx, SwapWantChanged e) {
		GraphKeys.adopt(tx, "Employee", e.employeeId().toString(), e.tenantId().toString());
		tx.run(SWAP_WANT, Map.of("employeeId", e.employeeId().toString(), "tenantId", e.tenantId().toString(),
				"slotId", e.slotId().toString(), "date", e.workDate().toString(), "active", e.active(), "at", nanos(e.occurredAt())));
		GraphKeys.touchEmployees(tx, e.tenantId().toString(), List.of(e.employeeId().toString()), nanos(e.occurredAt()));
	}
	private static void apply(org.neo4j.driver.TransactionContext tx, OvertimeMonthChanged e) {
		GraphKeys.adopt(tx, "Employee", e.employeeId().toString(), e.tenantId().toString());
		String month = monthKey(e.year(), e.month());
		tx.run(OVERTIME, Map.of("employeeId", e.employeeId().toString(), "tenantId", e.tenantId().toString(),
				"monthKey", month, "hoursKey", otKey(month), "atKey", otAtKey(month),
				"hours", e.otMinutes() / 60.0, "at", nanos(e.occurredAt())));
		GraphKeys.touchEmployees(tx, e.tenantId().toString(), List.of(e.employeeId().toString()), nanos(e.occurredAt()));
	}
}
