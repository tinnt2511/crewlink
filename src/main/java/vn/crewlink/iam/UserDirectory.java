package vn.crewlink.iam;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Tra cứu người nhận cho module thông báo và chat; chỉ trả định danh, liên hệ/hồ sơ tối thiểu của tài khoản. */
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

	/**
	 * Hồ sơ hiển thị tối thiểu của tài khoản (tên, avatar lấy từ nhân viên liên kết) cho module cần hiện
	 * người dùng cho người khác xem như chat — cố ý không trả phone/email để không lộ liên hệ.
	 * {@code tenantId}/{@code fullName} null khi tài khoản chưa gắn nhân viên.
	 */
	public record Profile(UUID userId, UUID tenantId, String fullName, String avatarUrl, boolean active) {}

	/** Tài khoản không tồn tại sẽ vắng mặt trong kết quả; tài khoản bị khoá vẫn có, với {@code active = false}. */
	public Map<UUID, Profile> profiles(Collection<UUID> userIds) {
		Map<UUID, Profile> result = new HashMap<>();
		if (userIds.isEmpty()) return result;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT u.id, e.tenant_id, e.full_name, e.avatar_url, u.status = 'ACTIVE' "
					+ "FROM users u LEFT JOIN employees e ON e.id = u.employee_id WHERE u.id = ANY (?)");
			ps.setArray(1, con.createArrayOf("uuid", userIds.toArray()));
			return ps;
		}, rs -> {
			UUID id = rs.getObject(1, UUID.class);
			result.put(id, new Profile(id, rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getBoolean(5)));
		});
		return result;
	}

	/** Một dòng danh bạ: phòng ban/chức danh để phân biệt người trùng tên; cố ý không có phone/email. */
	public record DirectoryEntry(UUID userId, String fullName, String avatarUrl, String orgUnitName, String positionTitle) {}

	/**
	 * Chữ có dấu tiếng Việt (thường) và bản không dấu tương ứng, cùng độ dài, cho {@code translate()} của Postgres:
	 * tìm "nguyen" phải ra "Nguyễn" mà không cần extension unaccent (không chắc có trên DB của khách).
	 */
	private static final String VI_ACCENTED = "àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ";
	private static final String VI_PLAIN = "aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd";

	/**
	 * Tài khoản ACTIVE đã gắn nhân viên, sắp theo tên. {@code tenantId} null thì không lọc công ty (tài khoản quản trị
	 * chưa gắn nhân viên ở triển khai single-tenant). {@code query} so khớp một phần tên, không phân biệt hoa thường/dấu.
	 */
	public List<DirectoryEntry> searchActive(UUID tenantId, UUID excludeUserId, String query, int offset, int limit) {
		String pattern = query == null || query.isBlank() ? null
				: "%" + plain(query.strip()).replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
		LocalDate today = LocalDate.now();
		return jdbc.query("""
				SELECT u.id, e.full_name, e.avatar_url, ouv.name, p.title
				FROM users u
				JOIN employees e ON e.id = u.employee_id
				LEFT JOIN LATERAL (
				    SELECT a.org_unit_id, a.position_id FROM employee_assignments a
				    WHERE a.employee_id = e.id AND a.status = 'ACTIVE' AND a.is_primary
				      AND a.effective_from <= ? AND (a.effective_to IS NULL OR a.effective_to > ?)
				    ORDER BY a.effective_from DESC LIMIT 1) a ON true
				LEFT JOIN org_unit_versions ouv ON ouv.org_unit_id = a.org_unit_id
				    AND ouv.effective_from <= ? AND (ouv.effective_to IS NULL OR ouv.effective_to > ?)
				LEFT JOIN positions p ON p.id = a.position_id
				WHERE u.status = 'ACTIVE' AND u.id <> ?
				  AND (CAST(? AS uuid) IS NULL OR e.tenant_id = ?)
				  AND (CAST(? AS text) IS NULL OR translate(lower(e.full_name), ?, ?) LIKE ?)
				ORDER BY e.full_name, u.id
				LIMIT ? OFFSET ?
				""",
				(rs, n) -> new DirectoryEntry(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5)),
				today, today, today, today, excludeUserId, tenantId, tenantId,
				pattern, VI_ACCENTED, VI_PLAIN, pattern, limit, offset);
	}

	/** Cùng quy tắc với translate() ở SQL để hai phía so khớp được với nhau. */
	static String plain(String s) {
		StringBuilder out = new StringBuilder(s.length());
		// Bảng chữ ở trên là dạng dựng sẵn (NFC); bàn phím/clipboard có thể gửi dạng tổ hợp (NFD) nên chuẩn hoá trước.
		for (char c : Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).toCharArray()) {
			int i = VI_ACCENTED.indexOf(c);
			out.append(i < 0 ? c : VI_PLAIN.charAt(i));
		}
		return out.toString();
	}

	public Optional<Contact> contact(UUID userId) {
		return jdbc.query("SELECT u.id, u.employee_id, u.phone, e.email FROM users u LEFT JOIN employees e ON e.id = u.employee_id WHERE u.id = ?",
				(rs, n) -> new Contact(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4)), userId)
				.stream().findFirst();
	}
}
