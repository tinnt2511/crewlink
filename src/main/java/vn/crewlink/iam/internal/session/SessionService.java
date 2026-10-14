package vn.crewlink.iam.internal.session;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.iam.internal.user.User;
import vn.crewlink.iam.internal.user.UserRepository;
import vn.crewlink.platform.SettingResponse;
import vn.crewlink.platform.SettingService;

/**
 * Gom ngữ cảnh phiên cho UI trong một lần gọi: permission/role đọc từ DB theo gán quyền đang hiệu lực
 * (không dùng claim JWT nên phản ánh ngay thay đổi quyền) và settings đã phân giải USER → TENANT → SYSTEM.
 */
@Service
@Transactional(readOnly = true)
class SessionService {
	record UserView(UUID id, UUID employeeId, String phone) {}
	record PermissionView(String code, String label, String module) {}
	record SessionView(UserView user, List<String> roles, List<PermissionView> permissions, List<SettingResponse> settings) {}

	private final UserRepository users;
	private final JdbcTemplate jdbc;
	private final SettingService settings;

	SessionService(UserRepository users, JdbcTemplate jdbc, SettingService settings) {
		this.users = users;
		this.jdbc = jdbc;
		this.settings = settings;
	}

	/** @return rỗng nếu tài khoản không tồn tại. */
	java.util.Optional<SessionView> session(UUID userId, UUID tenantId) {
		return users.findById(userId).map(user -> view(user, tenantId));
	}

	private SessionView view(User user, UUID tenantId) {
		LocalDate today = LocalDate.now();
		List<String> roles = jdbc.queryForList("""
				SELECT DISTINCT r.code FROM role_assignments a JOIN roles r ON r.id = a.role_id
				WHERE a.user_id = ? AND a.valid_from <= ? AND (a.valid_to IS NULL OR a.valid_to > ?)
				ORDER BY r.code
				""", String.class, user.getId(), today, today);
		List<PermissionView> permissions = jdbc.query("""
				SELECT DISTINCT p.code, p.name, p.module_name FROM role_assignments a
				JOIN role_permissions rp ON rp.role_id = a.role_id JOIN permissions p ON p.id = rp.permission_id
				WHERE a.user_id = ? AND a.valid_from <= ? AND (a.valid_to IS NULL OR a.valid_to > ?)
				ORDER BY p.module_name NULLS LAST, p.code
				""", (rs, n) -> new PermissionView(rs.getString(1), rs.getString(2), rs.getString(3)),
				user.getId(), today, today);
		return new SessionView(new UserView(user.getId(), user.getEmployeeId(), user.getPhone()), roles, permissions,
				settings.getUserPreferences(tenantId, user.getId()));
	}
}
