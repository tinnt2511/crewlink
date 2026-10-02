package vn.crewlink.employee;

import java.time.LocalDate;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Snapshot PostgreSQL cho module hợp đồng/chấm công, không trả dữ liệu nhạy cảm. */
@Service
@Transactional(readOnly = true)
public class EmployeeQuery {
	public record Summary(UUID id, UUID tenantId, String code, String fullName, LocalDate hiredAt, String status) {}
	public record Assignment(UUID orgUnitId, UUID workSiteId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
	private final JdbcTemplate jdbc;
	public EmployeeQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public Summary summary(UUID id) {
		return jdbc.query("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE id = ?",
				(rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)), id).stream().findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
	}
	public Assignment assignmentAt(UUID id, LocalDate date) {
		return jdbc.query("SELECT org_unit_id, work_site_id, effective_from, effective_to FROM employee_assignments "
				+ "WHERE employee_id = ? AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
				(rs, n) -> new Assignment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class)), id, date, date)
				.stream().findFirst().orElseThrow(() -> new NoSuchElementException("Nhân viên chưa có điều động hiệu lực"));
	}
}
