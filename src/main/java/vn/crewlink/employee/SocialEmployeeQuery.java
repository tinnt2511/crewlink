package vn.crewlink.employee;

import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.internal.access.EmployeeAccess;

/** Social chỉ nhận projection allowlist; cột riêng tư không đi qua API liên module. */
@Service
public class SocialEmployeeQuery {
	private final JdbcTemplate jdbc;
	private final EmployeeAccess access;

	public SocialEmployeeQuery(JdbcTemplate jdbc, EmployeeAccess access) {
		this.jdbc = jdbc; this.access = access;
	}

	@Transactional(readOnly = true)
	public SocialEmployeeProfile get(UUID id) {
		access.requireEmployee(EmployeePermissions.EMPLOYEE_SOCIAL_READ, id);
		return jdbc.query("SELECT id, full_name, avatar_url, "
				+ "CASE WHEN social_phone_visible THEN phone END AS phone, "
				+ "CASE WHEN social_email_visible THEN email END AS email, "
				+ "CASE WHEN social_birth_date_visible THEN birth_date END AS birth_date "
				+ "FROM employees WHERE id = ?", (rs, row) -> new SocialEmployeeProfile(
					rs.getObject("id", UUID.class), rs.getString("full_name"), rs.getString("avatar_url"),
					rs.getString("phone"), rs.getString("email"), rs.getObject("birth_date", java.time.LocalDate.class)), id)
				.stream().findFirst().orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
	}
}
