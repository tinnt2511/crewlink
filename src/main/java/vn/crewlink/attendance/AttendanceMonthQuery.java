package vn.crewlink.attendance;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đọc snapshot bảng công đã chốt cho payroll. Chỉ trả dữ liệu của tháng đã khóa (ADR-03):
 * tháng chưa chốt cho kết quả rỗng và consumer phải coi đó là "chưa có bảng công".
 */
@Service
@Transactional(readOnly = true)
public class AttendanceMonthQuery {
	public record Line(UUID employeeId, int workedMinutes, int daysPresent, int explanationDays) {}
	private final JdbcTemplate jdbc;
	public AttendanceMonthQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public boolean isClosed(UUID tenantId, int year, int month) {
		Integer count = jdbc.queryForObject("SELECT count(*) FROM attendance_month_closures WHERE tenant_id = ? AND year = ? AND month = ?",
				Integer.class, tenantId, year, month);
		return count != null && count > 0;
	}
	public List<Line> lines(UUID tenantId, int year, int month) {
		return jdbc.query("""
				SELECT l.employee_id, l.worked_minutes, l.days_present, l.explanation_days
				FROM attendance_month_lines l JOIN attendance_month_closures c ON c.id = l.closure_id
				WHERE c.tenant_id = ? AND c.year = ? AND c.month = ?
				""", (rs, n) -> new Line(rs.getObject(1, UUID.class), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
				tenantId, year, month);
	}
}
