package vn.crewlink.attendance;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Snapshot xuất báo cáo; chỉ trả định danh và thời gian, không truy cập bảng nội bộ từ module khác. */
@Service
@Transactional(readOnly = true)
public class AttendanceReportQuery {
	public record Row(UUID employeeId, UUID workSiteId, String source, String direction,
			String externalEventId, Instant occurredAt) {}
	private final JdbcTemplate jdbc;
	public AttendanceReportQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public List<Row> punches(UUID tenantId, Instant from, Instant to) {
		return jdbc.query("SELECT employee_id, work_site_id, source, direction, external_event_id, occurred_at "
				+ "FROM attendance_punches WHERE tenant_id = ? AND occurred_at >= ? AND occurred_at < ? ORDER BY occurred_at, id LIMIT 100000",
				(rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
						rs.getString(5), rs.getTimestamp(6).toInstant()), tenantId,
					java.sql.Timestamp.from(from), java.sql.Timestamp.from(to));
	}
}
