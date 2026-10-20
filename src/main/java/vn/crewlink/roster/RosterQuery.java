package vn.crewlink.roster;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Snapshot PostgreSQL của dữ liệu đồ thị, dùng cho job đối soát Neo4j (graph). Trả lại đúng dạng event để
 * consumer áp dụng lại bằng cùng logic projector.
 */
@Service
@Transactional(readOnly = true)
public class RosterQuery {
	public record Snapshot(List<SkillChanged> skills, List<LineChanged> lines, List<EmployeeSkillsChanged> profiles,
			List<ShiftSlotChanged> slots, List<SwapWantChanged> wants) {}
	private final JdbcTemplate jdbc;
	public RosterQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public Snapshot snapshot() {
		Instant now = Instant.now();
		List<SkillChanged> skills = jdbc.query("SELECT tenant_id, id, code, name FROM roster_skills",
				(rs, n) -> new SkillChanged(id(rs, 1), id(rs, 2), rs.getString(3), rs.getString(4), now));

		Map<UUID, List<LineChanged.Requirement>> requirements = new HashMap<>();
		jdbc.query("SELECT line_id, skill_id, min_level FROM roster_line_requirements", rs -> {
			requirements.computeIfAbsent(id(rs, 1), k -> new ArrayList<>()).add(new LineChanged.Requirement(id(rs, 2), rs.getInt(3)));
		});
		List<LineChanged> lines = jdbc.query("SELECT tenant_id, id, code, name FROM roster_lines",
				(rs, n) -> new LineChanged(id(rs, 1), id(rs, 2), rs.getString(3), rs.getString(4),
						requirements.getOrDefault(id(rs, 2), List.of()), now));

		Map<UUID, Map<UUID, Integer>> levels = new HashMap<>();
		jdbc.query("SELECT profile_id, skill_id, level FROM roster_employee_skills", rs -> {
			levels.computeIfAbsent(id(rs, 1), k -> new LinkedHashMap<>()).put(id(rs, 2), rs.getInt(3));
		});
		List<EmployeeSkillsChanged> profiles = jdbc.query("SELECT id, tenant_id, employee_id FROM roster_employee_skill_profiles",
				(rs, n) -> new EmployeeSkillsChanged(id(rs, 2), id(rs, 3), levels.getOrDefault(id(rs, 1), Map.of()), now));

		Map<UUID, Set<UUID>> members = new HashMap<>();
		jdbc.query("SELECT slot_id, employee_id FROM roster_slot_members", rs -> {
			members.computeIfAbsent(id(rs, 1), k -> new HashSet<>()).add(id(rs, 2));
		});
		List<ShiftSlotChanged> slots = jdbc.query("SELECT tenant_id, id, line_id, work_date, start_at, end_at FROM roster_slots",
				(rs, n) -> new ShiftSlotChanged(id(rs, 1), id(rs, 2), id(rs, 3), rs.getObject(4, java.time.LocalDate.class),
						rs.getObject(5, java.time.OffsetDateTime.class).toInstant(), rs.getObject(6, java.time.OffsetDateTime.class).toInstant(),
						members.getOrDefault(id(rs, 2), Set.of()), now));

		List<SwapWantChanged> wants = jdbc.query("SELECT w.tenant_id, w.employee_id, w.slot_id, s.work_date FROM roster_swap_wants w "
				+ "JOIN roster_slots s ON s.id = w.slot_id", (rs, n) -> new SwapWantChanged(id(rs, 1), id(rs, 2), id(rs, 3),
				rs.getObject(4, java.time.LocalDate.class), true, now));
		return new Snapshot(skills, lines, profiles, slots, wants);
	}

	private static UUID id(ResultSet rs, int column) throws SQLException { return rs.getObject(column, UUID.class); }
}
