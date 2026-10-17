package vn.crewlink.iam;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tra cứu người nhận cho module thông báo; chỉ trả định danh và liên hệ tối thiểu của tài khoản đang hoạt động. */
@Service
@Transactional(readOnly = true)
public class UserDirectory {
	public record Contact(UUID userId, UUID employeeId, String phone, String email) {}
	private final JdbcTemplate jdbc;
	public UserDirectory(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	/** Nhân viên → tài khoản ACTIVE (nhân viên không có tài khoản sẽ vắng mặt trong kết quả). */
	public Map<UUID, UUID> usersOfEmployees(Collection<UUID> employeeIds) {
		Map<UUID, UUID> result = new HashMap<>();
		if (employeeIds.isEmpty()) return result;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT employee_id, id FROM users WHERE status = 'ACTIVE' AND employee_id = ANY (?)");
			ps.setArray(1, con.createArrayOf("uuid", employeeIds.toArray()));
			return ps;
		}, rs -> { result.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)); });
		return result;
	}

	/** Tài khoản → nhân viên gắn với tài khoản đó (tài khoản không gắn nhân viên sẽ vắng mặt trong kết quả). */
	public Map<UUID, UUID> employeesOfUsers(Collection<UUID> userIds) {
		Map<UUID, UUID> result = new HashMap<>();
		if (userIds.isEmpty()) return result;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT id, employee_id FROM users WHERE employee_id IS NOT NULL AND id = ANY (?)");
			ps.setArray(1, con.createArrayOf("uuid", userIds.toArray()));
			return ps;
		}, rs -> { result.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)); });
		return result;
	}

	/** Tài khoản đang có permission trong phạm vi COMPANY của tenant (hoặc toàn hệ thống). */
	public List<UUID> usersWithPermission(UUID tenantId, String permission) {
		return jdbc.queryForList("""
				SELECT DISTINCT u.id FROM users u JOIN role_assignments a ON a.user_id = u.id
				JOIN role_permissions rp ON rp.role_id = a.role_id JOIN permissions p ON p.id = rp.permission_id
				WHERE u.status = 'ACTIVE' AND p.code = ? AND a.scope_type = 'COMPANY' AND (a.scope_id IS NULL OR a.scope_id = ?)
				AND a.valid_from <= ? AND (a.valid_to IS NULL OR a.valid_to > ?)
				""", UUID.class, permission, tenantId, LocalDate.now(), LocalDate.now());
	}

	public Optional<Contact> contact(UUID userId) {
		return jdbc.query("SELECT u.id, u.employee_id, u.phone, e.email FROM users u LEFT JOIN employees e ON e.id = u.employee_id WHERE u.id = ?",
				(rs, n) -> new Contact(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4)), userId)
				.stream().findFirst();
	}
}
