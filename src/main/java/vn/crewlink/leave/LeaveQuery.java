package vn.crewlink.leave;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đơn đã duyệt giao với khoảng ngày, cho engine công ngày; chỉ trả loại, ngày và số phút. */
@Service
@Transactional(readOnly = true)
public class LeaveQuery {
	public record Approved(UUID employeeId, String kind, LocalDate startDate, LocalDate endDate, Integer requestedMinutes, UUID id) {
		public Approved(UUID employeeId, String kind, LocalDate startDate, LocalDate endDate, Integer requestedMinutes) { this(employeeId, kind, startDate, endDate, requestedMinutes, null); }
	}
	private final JdbcTemplate jdbc;
	public LeaveQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	/** @param employeeId null để lấy toàn tenant. */
	public List<Approved> approved(UUID tenantId, UUID employeeId, LocalDate from, LocalDate to) {
		String sql = "SELECT employee_id, kind, start_date, end_date, requested_minutes, id FROM leave_requests "
				+ "WHERE tenant_id = ? AND status = 'APPROVED' AND start_date <= ? AND end_date >= ?"
				+ (employeeId == null ? "" : " AND employee_id = ?");
		var mapper = (org.springframework.jdbc.core.RowMapper<Approved>) (rs, n) -> new Approved(rs.getObject(1, UUID.class),
				rs.getString(2), rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class), (Integer) rs.getObject(5), rs.getObject(6, UUID.class));
		return employeeId == null ? jdbc.query(sql, mapper, tenantId, to, from) : jdbc.query(sql, mapper, tenantId, to, from, employeeId);
	}

	/** Đơn nghỉ làm vắng mặt cả ngày đã duyệt ({@link LeaveKinds#ABSENCE}) của công ty, dạng {@link LeaveDecided}; cho job đối soát đồ thị. */
	public List<LeaveDecided> absenceSnapshot(UUID tenantId) {
		java.time.Instant now = java.time.Instant.now();
		return jdbc.query("SELECT employee_id, kind, start_date, end_date FROM leave_requests WHERE tenant_id = ? AND status = 'APPROVED' AND kind = ANY (?)",
				ps -> { ps.setObject(1, tenantId); ps.setArray(2, ps.getConnection().createArrayOf("varchar", LeaveKinds.ABSENCE.toArray())); },
				(rs, n) -> new LeaveDecided(tenantId, rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, java.time.LocalDate.class),
						rs.getObject(4, java.time.LocalDate.class), "APPROVED", now));
	}
}
