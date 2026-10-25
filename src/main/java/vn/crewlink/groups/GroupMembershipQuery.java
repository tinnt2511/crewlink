package vn.crewlink.groups;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * API công khai cho module khác (vd. sự kiện) hỏi vai trò của nhân viên trong nhóm.
 * Đọc thẳng bảng bằng JDBC giống {@code EmployeeQuery} để không lộ entity trong {@code internal}.
 */
@Service
@Transactional(readOnly = true)
public class GroupMembershipQuery {
	private static final Set<String> MANAGERS = Set.of("OWNER", "ADMIN");
	private static final String SUMMARY_COLUMNS = """
			SELECT g.id, g.name, g.description, g.type, g.visibility, g.parent_id,
			       (SELECT count(*) FROM group_members m WHERE m.group_id = g.id) AS member_count
			FROM employee_groups g
			""";

	/** Thông tin công khai của một nhóm còn hoạt động (không gồm danh sách thành viên). */
	public record GroupSummary(UUID id, String name, String description, String type, String visibility, UUID parentId, int memberCount) {}
	/** Một dòng thành viên hiện hành, dùng cho đồng bộ đồ thị. */
	public record Membership(UUID groupId, UUID employeeId, String role) {}
	private final JdbcTemplate jdbc;

	public GroupMembershipQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	/** Vai trò OWNER / ADMIN / MEMBER, rỗng nếu không phải thành viên hoặc nhóm đã xoá. */
	public Optional<String> roleOf(UUID tenantId, UUID groupId, UUID employeeId) {
		return jdbc.query("""
				SELECT m.role FROM group_members m JOIN employee_groups g ON g.id = m.group_id
				WHERE g.tenant_id = ? AND g.id = ? AND m.employee_id = ? AND g.deleted_at IS NULL
				""", (rs, n) -> rs.getString(1), tenantId, groupId, employeeId).stream().findFirst();
	}

	public boolean canManage(UUID tenantId, UUID groupId, UUID employeeId) {
		return roleOf(tenantId, groupId, employeeId).filter(MANAGERS::contains).isPresent();
	}

	public boolean isActive(UUID tenantId, UUID groupId) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM employee_groups WHERE tenant_id = ? AND id = ? AND deleted_at IS NULL",
				Integer.class, tenantId, groupId);
		return count != null && count > 0;
	}

	/** Các nhóm còn hoạt động mà nhân viên đang là thành viên; dùng để dựng lịch của một người. */
	public Set<UUID> groupIdsOf(UUID tenantId, UUID employeeId) {
		return new HashSet<>(jdbc.query("""
				SELECT m.group_id FROM group_members m JOIN employee_groups g ON g.id = m.group_id
				WHERE g.tenant_id = ? AND m.employee_id = ? AND g.deleted_at IS NULL
				""", (rs, n) -> rs.getObject(1, UUID.class), tenantId, employeeId));
	}

	/** Nhân viên đang là thành viên của nhóm (rỗng nếu nhóm đã xoá). */
	public List<UUID> memberIds(UUID tenantId, UUID groupId) {
		return jdbc.query("""
				SELECT m.employee_id FROM group_members m JOIN employee_groups g ON g.id = m.group_id
				WHERE g.tenant_id = ? AND g.id = ? AND g.deleted_at IS NULL
				""", (rs, n) -> rs.getObject(1, UUID.class), tenantId, groupId);
	}

	/** Tên nhóm theo id, kể cả nhóm đã xoá mềm để lịch cũ vẫn hiện được tên. */
	public Map<UUID, String> names(UUID tenantId, Collection<UUID> groupIds) {
		Map<UUID, String> result = new HashMap<>();
		if (groupIds.isEmpty()) return result;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT id, name FROM employee_groups WHERE tenant_id = ? AND id = ANY (?)");
			ps.setObject(1, tenantId);
			ps.setArray(2, con.createArrayOf("uuid", groupIds.toArray()));
			return ps;
		}, rs -> { result.put(rs.getObject(1, UUID.class), rs.getString(2)); });
		return result;
	}

	/** Thành viên hiện hành của nhóm và vai trò; rỗng nếu nhóm đã xoá. */
	public Map<UUID, String> rolesIn(UUID tenantId, UUID groupId) {
		Map<UUID, String> result = new LinkedHashMap<>();
		jdbc.query("""
				SELECT m.employee_id, m.role FROM group_members m JOIN employee_groups g ON g.id = m.group_id
				WHERE g.tenant_id = ? AND g.id = ? AND g.deleted_at IS NULL ORDER BY m.employee_id
				""", rs -> { result.put(rs.getObject(1, UUID.class), rs.getString(2)); }, tenantId, groupId);
		return result;
	}

	/** Mọi thành viên của mọi nhóm còn hoạt động trong tenant (đối soát đồ thị). */
	public List<Membership> membershipSnapshot(UUID tenantId) {
		return jdbc.query("""
				SELECT m.group_id, m.employee_id, m.role FROM group_members m JOIN employee_groups g ON g.id = m.group_id
				WHERE g.tenant_id = ? AND g.deleted_at IS NULL
				""", (rs, n) -> new Membership(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)), tenantId);
	}

	/** Id các nhóm còn hoạt động của tenant (kể cả nhóm chưa có ai, dù quy tắc luôn giữ một chủ nhóm). */
	public Set<UUID> activeGroupIds(UUID tenantId) {
		return new HashSet<>(jdbc.query("SELECT id FROM employee_groups WHERE tenant_id = ? AND deleted_at IS NULL",
				(rs, n) -> rs.getObject(1, UUID.class), tenantId));
	}

	/** Thông tin các nhóm còn hoạt động trong danh sách id; nhóm đã xoá hoặc khác tenant bị bỏ qua. */
	public List<GroupSummary> summaries(UUID tenantId, Collection<UUID> groupIds) {
		if (groupIds.isEmpty()) return List.of();
		return jdbc.query(con -> {
			var ps = con.prepareStatement(SUMMARY_COLUMNS + " WHERE g.tenant_id = ? AND g.id = ANY (?) AND g.deleted_at IS NULL");
			ps.setObject(1, tenantId);
			ps.setArray(2, con.createArrayOf("uuid", groupIds.toArray()));
			return ps;
		}, (rs, n) -> summary(rs));
	}

	/** Nhóm công khai đông thành viên nhất, dùng làm gợi ý khi chưa có dữ liệu quan hệ. */
	public List<GroupSummary> popular(UUID tenantId, int limit) {
		return jdbc.query(SUMMARY_COLUMNS + " WHERE g.tenant_id = ? AND g.deleted_at IS NULL AND g.visibility = 'PUBLIC'"
				+ " ORDER BY member_count DESC, g.name LIMIT ?", (rs, n) -> summary(rs), tenantId, limit);
	}

	/** Nhóm mà nhân viên đang có yêu cầu tham gia chờ duyệt. */
	public Set<UUID> pendingGroupIdsOf(UUID tenantId, UUID employeeId) {
		return new HashSet<>(jdbc.query("SELECT group_id FROM group_join_requests WHERE tenant_id = ? AND employee_id = ? AND status = 'PENDING'",
				(rs, n) -> rs.getObject(1, UUID.class), tenantId, employeeId));
	}

	private static GroupSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
		return new GroupSummary(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("description"), rs.getString("type"),
				rs.getString("visibility"), rs.getObject("parent_id", UUID.class), rs.getInt("member_count"));
	}
}
