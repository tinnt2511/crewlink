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

	/** Trạng thái đầy đủ của MỘT công ty (đối soát chạy theo từng tenant để giữ snapshot nhỏ). */
	public Snapshot snapshot(UUID tenantId) {
		Instant now = Instant.now();
		List<SkillChanged> skills = jdbc.query("SELECT tenant_id, id, code, name FROM roster_skills WHERE tenant_id = ?",
				(rs, n) -> new SkillChanged(id(rs, 1), id(rs, 2), rs.getString(3), rs.getString(4), now), tenantId);

		Map<UUID, List<LineChanged.Requirement>> requirements = new HashMap<>();
		jdbc.query("SELECT r.line_id, r.skill_id, r.min_level FROM roster_line_requirements r JOIN roster_lines l ON l.id = r.line_id WHERE l.tenant_id = ?", rs -> {
			requirements.computeIfAbsent(id(rs, 1), k -> new ArrayList<>()).add(new LineChanged.Requirement(id(rs, 2), rs.getInt(3)));
		}, tenantId);
		List<LineChanged> lines = jdbc.query("SELECT tenant_id, id, code, name FROM roster_lines WHERE tenant_id = ?",
				(rs, n) -> new LineChanged(id(rs, 1), id(rs, 2), rs.getString(3), rs.getString(4),
						requirements.getOrDefault(id(rs, 2), List.of()), now), tenantId);

		Map<UUID, Map<UUID, Integer>> levels = new HashMap<>();
		jdbc.query("SELECT k.profile_id, k.skill_id, k.level FROM roster_employee_skills k JOIN roster_employee_skill_profiles p ON p.id = k.profile_id WHERE p.tenant_id = ?", rs -> {
			levels.computeIfAbsent(id(rs, 1), k -> new LinkedHashMap<>()).put(id(rs, 2), rs.getInt(3));
		}, tenantId);
		List<EmployeeSkillsChanged> profiles = jdbc.query("SELECT id, tenant_id, employee_id FROM roster_employee_skill_profiles WHERE tenant_id = ?",
				(rs, n) -> new EmployeeSkillsChanged(id(rs, 2), id(rs, 3), levels.getOrDefault(id(rs, 1), Map.of()), now), tenantId);

		Map<UUID, Set<UUID>> members = new HashMap<>();
		jdbc.query("SELECT m.slot_id, m.employee_id FROM roster_slot_members m JOIN roster_slots s ON s.id = m.slot_id WHERE s.tenant_id = ?", rs -> {
			members.computeIfAbsent(id(rs, 1), k -> new HashSet<>()).add(id(rs, 2));
		}, tenantId);
		List<ShiftSlotChanged> slots = jdbc.query("SELECT tenant_id, id, line_id, work_date, start_at, end_at FROM roster_slots WHERE tenant_id = ?",
				(rs, n) -> new ShiftSlotChanged(id(rs, 1), id(rs, 2), id(rs, 3), rs.getObject(4, java.time.LocalDate.class),
						rs.getObject(5, java.time.OffsetDateTime.class).toInstant(), rs.getObject(6, java.time.OffsetDateTime.class).toInstant(),
						members.getOrDefault(id(rs, 2), Set.of()), now), tenantId);

		List<SwapWantChanged> wants = jdbc.query("SELECT w.tenant_id, w.employee_id, w.slot_id, s.work_date FROM roster_swap_wants w "
				+ "JOIN roster_slots s ON s.id = w.slot_id WHERE w.tenant_id = ?", (rs, n) -> new SwapWantChanged(id(rs, 1), id(rs, 2), id(rs, 3),
				rs.getObject(4, java.time.LocalDate.class), true, now), tenantId);
		return new Snapshot(skills, lines, profiles, slots, wants);
	}

	private static UUID id(ResultSet rs, int column) throws SQLException { return rs.getObject(column, UUID.class); }
}
