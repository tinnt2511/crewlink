package vn.crewlink.graph.internal;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Đọc dữ liệu ca/kỹ năng/OT thẳng từ Postgres cho các truy vấn gợi ý thay ca và vòng đổi ca. */
@Component
class RosterGraphData {
	/** Ô ca: {@code startAt/endAt} là epoch giây, {@code date} dạng {@code YYYY-MM-DD}, {@code requirements} là kỹ năng → cấp tối thiểu của dây chuyền. */
	record Slot(long startAt, long endAt, double hours, String date, Map<String, Integer> requirements) {}
	/** Người: kỹ năng → cấp, các ô ca đang giữ, và giờ OT theo tháng {@code YYYY-MM}. */
	record Person(Map<String, Integer> skills, List<long[]> roster, List<String> rosterIds, Map<String, Double> otHoursByMonth) {}
	/** Cạnh "người muốn nhận ô ca đang do người khác giữ". */
	record WantEdge(String wanter, String slot, String holder) {}
	record SlotInfo(LocalDate date, double hours) {}
	record Suggestion(String id, double ot, double otAfter, int score) {}

	private static final String SLOT_EXPR = "EXTRACT(EPOCH FROM s.start_at)::bigint AS start_at, EXTRACT(EPOCH FROM s.end_at)::bigint AS end_at, "
			+ "EXTRACT(EPOCH FROM (s.end_at - s.start_at)) / 3600.0 AS hours";

	private final JdbcClient jdbc;
	RosterGraphData(JdbcClient jdbc) { this.jdbc = jdbc; }

	SlotInfo slotInfo(UUID tenantId, UUID slotId) {
		return jdbc.sql("SELECT s.work_date, EXTRACT(EPOCH FROM (s.end_at - s.start_at)) / 3600.0 FROM roster_slots s WHERE s.id = :id AND s.tenant_id = :tenantId")
				.param("id", slotId).param("tenantId", tenantId)
				.query((rs, i) -> new SlotInfo(rs.getObject(1, LocalDate.class), rs.getDouble(2))).optional().orElse(null);
	}

	/**
	 * Người thay ca: đang ACTIVE, chưa nằm trong ô ca, đủ cấp mọi kỹ năng dây chuyền, không trùng ca và nghỉ ≥ {@code restSeconds} so với
	 * mọi ca khác, OT tháng của ô ca + giờ ca ≤ {@code capHours}. Xếp theo OT tăng dần, tổng cấp kỹ năng giảm dần rồi mã nhân viên.
	 */
	List<Suggestion> suggest(UUID tenantId, UUID slotId, UUID excludeId, long restSeconds, double capHours, int fetch) {
		return jdbc.sql("""
				WITH slot AS (
				    SELECT s.id, s.line_id, s.work_date, s.start_at, s.end_at, EXTRACT(EPOCH FROM (s.end_at - s.start_at)) / 3600.0 AS hours
				      FROM roster_slots s WHERE s.id = :slotId AND s.tenant_id = :tenantId
				), cand AS (
				    SELECT e.id,
				           COALESCE((SELECT SUM(d.ot_weekday_minutes + d.ot_rest_minutes + d.ot_holiday_minutes) FROM attendance_daily d
				                      WHERE d.employee_id = e.id AND d.work_date >= date_trunc('month', slot.work_date)::date
				                        AND d.work_date < (date_trunc('month', slot.work_date) + interval '1 month')::date), 0) / 60.0 AS ot,
				           COALESCE((SELECT SUM(k.level) FROM roster_line_requirements r
				                       JOIN roster_employee_skill_profiles p ON p.employee_id = e.id
				                       JOIN roster_employee_skills k ON k.profile_id = p.id AND k.skill_id = r.skill_id
				                      WHERE r.line_id = slot.line_id), 0) AS score,
				           slot.hours AS hours
				      FROM slot, employees e
				     WHERE e.tenant_id = :tenantId AND e.status = 'ACTIVE' AND e.id <> :excludeId
				       AND NOT EXISTS (SELECT 1 FROM roster_slot_members m WHERE m.slot_id = slot.id AND m.employee_id = e.id)
				       AND NOT EXISTS (SELECT 1 FROM roster_line_requirements r WHERE r.line_id = slot.line_id AND NOT EXISTS (
				               SELECT 1 FROM roster_employee_skill_profiles p JOIN roster_employee_skills k ON k.profile_id = p.id
				                WHERE p.employee_id = e.id AND k.skill_id = r.skill_id AND k.level >= r.min_level))
				       AND NOT EXISTS (SELECT 1 FROM roster_slot_members m JOIN roster_slots o ON o.id = m.slot_id
				                        WHERE m.employee_id = e.id
				                          AND o.start_at < slot.end_at + make_interval(secs => :restSeconds)
				                          AND o.end_at + make_interval(secs => :restSeconds) > slot.start_at)
				)
				SELECT c.id, c.ot, c.ot + c.hours AS ot_after, c.score FROM cand c JOIN employees e ON e.id = c.id
				 WHERE c.ot + c.hours <= :capHours
				 ORDER BY c.ot ASC, c.score DESC, c.id
				 LIMIT :fetch
				""").param("tenantId", tenantId).param("slotId", slotId)
				.param("excludeId", excludeId == null ? new UUID(0, 0) : excludeId).param("restSeconds", (double) restSeconds)
				.param("capHours", capHours).param("fetch", fetch)
				.query((rs, i) -> new Suggestion(rs.getString(1), rs.getDouble(2), rs.getDouble(3), rs.getInt(4))).list();
	}

	/** Cạnh muốn-đổi còn hiệu lực của các ô ca có ngày trong [from, to]: người muốn nhận → ô ca → người đang giữ (khác chính họ). */
	List<WantEdge> wantEdges(UUID tenantId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT w.employee_id, w.slot_id, m.employee_id
				  FROM roster_swap_wants w JOIN roster_slots s ON s.id = w.slot_id
				  JOIN roster_slot_members m ON m.slot_id = s.id AND m.employee_id <> w.employee_id
				 WHERE w.tenant_id = :tenantId AND s.work_date BETWEEN :from AND :to
				""").param("tenantId", tenantId).param("from", Date.valueOf(from)).param("to", Date.valueOf(to))
				.query((rs, i) -> new WantEdge(rs.getString(1), rs.getString(2), rs.getString(3))).list();
	}

	Map<String, Slot> slots(UUID tenantId, Collection<String> ids) {
		Map<String, Slot> result = new HashMap<>();
		if (ids.isEmpty()) return result;
		List<UUID> uuids = ids.stream().map(UUID::fromString).toList();
		Map<String, Map<String, Integer>> reqs = new HashMap<>();
		jdbc.sql("SELECT s.id, r.skill_id, r.min_level FROM roster_slots s JOIN roster_line_requirements r ON r.line_id = s.line_id WHERE s.tenant_id = :tenantId AND s.id IN (:ids)")
				.param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> { reqs.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getInt(3)); return null; }).list();
		jdbc.sql("SELECT s.id, " + SLOT_EXPR + ", s.work_date FROM roster_slots s WHERE s.tenant_id = :tenantId AND s.id IN (:ids)")
				.param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> { result.put(rs.getString(1), new Slot(rs.getLong(2), rs.getLong(3), rs.getDouble(4), rs.getObject(5, LocalDate.class).toString(),
						reqs.getOrDefault(rs.getString(1), Map.of()))); return null; }).list();
		return result;
	}

	Map<String, Person> people(UUID tenantId, Collection<String> ids) {
		Map<String, Person> result = new HashMap<>();
		if (ids.isEmpty()) return result;
		List<UUID> uuids = ids.stream().map(UUID::fromString).toList();
		Map<String, Map<String, Integer>> skills = new HashMap<>();
		Map<String, List<long[]>> roster = new HashMap<>();
		Map<String, List<String>> rosterIds = new HashMap<>();
		Map<String, Map<String, Double>> ot = new HashMap<>();
		jdbc.sql("""
				SELECT p.employee_id, k.skill_id, k.level FROM roster_employee_skill_profiles p JOIN roster_employee_skills k ON k.profile_id = p.id
				 WHERE p.tenant_id = :tenantId AND p.employee_id IN (:ids)
				""").param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> { skills.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getInt(3)); return null; }).list();
		jdbc.sql("""
				SELECT m.employee_id, s.id, EXTRACT(EPOCH FROM s.start_at)::bigint, EXTRACT(EPOCH FROM s.end_at)::bigint
				  FROM roster_slot_members m JOIN roster_slots s ON s.id = m.slot_id WHERE s.tenant_id = :tenantId AND m.employee_id IN (:ids)
				""").param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> {
					rosterIds.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(rs.getString(2));
					roster.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new long[] { rs.getLong(3), rs.getLong(4) });
					return null;
				}).list();
		jdbc.sql("""
				SELECT employee_id, to_char(work_date, 'YYYY-MM'), SUM(ot_weekday_minutes + ot_rest_minutes + ot_holiday_minutes) / 60.0
				  FROM attendance_daily WHERE tenant_id = :tenantId AND employee_id IN (:ids) GROUP BY employee_id, to_char(work_date, 'YYYY-MM')
				""").param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> { ot.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getDouble(3)); return null; }).list();
		jdbc.sql("SELECT id FROM employees WHERE tenant_id = :tenantId AND id IN (:ids)").param("tenantId", tenantId).param("ids", uuids)
				.query((rs, i) -> rs.getString(1)).list()
				.forEach(id -> result.put(id, new Person(skills.getOrDefault(id, Map.of()), roster.getOrDefault(id, List.of()),
						rosterIds.getOrDefault(id, List.of()), ot.getOrDefault(id, Map.of()))));
		return result;
	}
}
