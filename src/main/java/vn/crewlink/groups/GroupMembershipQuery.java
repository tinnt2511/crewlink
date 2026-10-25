package vn.crewlink.groups;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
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
}
