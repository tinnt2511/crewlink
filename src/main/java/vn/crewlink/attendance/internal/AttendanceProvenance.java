package vn.crewlink.attendance.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Kho nguồn gốc ngày công ({@code attendance_daily_sources}): chỉ khóa tham chiếu. Ghi bằng JDBC thuần theo lô vì mỗi ngày công có thể có hàng chục
 * liên kết và engine tính lại cả tháng của cả công ty; qua JPA sẽ nạp một entity cho mỗi liên kết mà không dùng tới.
 * Bất biến sau khi chốt tháng nhờ engine công không tính lại tháng đã chốt (xem {@code DailyAttendanceService.recalculate}).
 */
@Component
class AttendanceProvenance {
	static final String RECORDED = "RECORDED", DERIVED = "DERIVED";
	static final String PUNCH = "PUNCH", LEAVE = "LEAVE", EXPLANATION = "EXPLANATION", ROSTER = "ROSTER", MANUAL = "MANUAL", VOID = "VOID";
	record Link(String type, UUID id, UUID related) {}
	/** Điều chỉnh của HR gắn với một log: {@code type} là MANUAL hoặc VOID. */
	record Adjustment(String type, UUID id, UUID punchId, Instant at) {}
	record Stored(UUID dailyId, Link link, String origin, String direction, String punchSource, Instant at, String leaveKind) {}
	private final JdbcTemplate jdbc;
	AttendanceProvenance(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	/** Thay toàn bộ liên kết của các ngày công bằng tập mới (tính lại thì thay thế, không cộng dồn). */
	void replace(Map<UUID, List<Link>> linksByDaily, String origin) {
		if (linksByDaily.isEmpty()) return;
		List<Object[]> rows = new ArrayList<>();
		linksByDaily.forEach((dailyId, links) -> links.forEach(l -> rows.add(new Object[] {dailyId, l.type(), l.id(), l.related(), origin})));
		jdbc.batchUpdate("DELETE FROM attendance_daily_sources WHERE daily_id = ?", linksByDaily.keySet().stream().map(id -> new Object[] {id}).toList());
		jdbc.batchUpdate("INSERT INTO attendance_daily_sources (daily_id, source_type, source_id, related_id, origin) VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING", rows);
	}

	/** Điều chỉnh (nhập tay/hủy) của các log có giờ trong khoảng, theo nhân viên; {@code employeeId} null để lấy cả công ty. */
	Map<UUID, List<Adjustment>> adjustments(UUID tenantId, UUID employeeId, Instant from, Instant to) {
		Map<UUID, List<Adjustment>> result = new HashMap<>();
		String filter = employeeId == null ? "" : " AND p.employee_id = ?";
		Object[] args = employeeId == null ? new Object[] {tenantId, java.sql.Timestamp.from(from), java.sql.Timestamp.from(to)}
				: new Object[] {tenantId, java.sql.Timestamp.from(from), java.sql.Timestamp.from(to), employeeId};
		for (String type : new String[] {VOID, MANUAL}) {
			String table = type.equals(VOID) ? "attendance_punch_voids" : "attendance_manual_entries";
			jdbc.query("SELECT a.id, a.punch_id, p.employee_id, p.occurred_at FROM " + table + " a JOIN attendance_punches p ON p.id = a.punch_id "
					+ "WHERE p.tenant_id = ? AND p.occurred_at >= ? AND p.occurred_at < ?" + filter,
					rs -> { result.computeIfAbsent(rs.getObject(3, UUID.class), k -> new ArrayList<>()).add(new Adjustment(type, rs.getObject(1, UUID.class),
							rs.getObject(2, UUID.class), rs.getObject(4, java.time.OffsetDateTime.class).toInstant())); }, args);
		}
		return result;
	}

	/** Liên kết đã lưu của các ngày công, kèm nhãn hiển thị nối từ bảng gốc (hướng/nguồn/giờ log, loại đơn). */
	List<Stored> load(Collection<UUID> dailyIds) {
		if (dailyIds.isEmpty()) return List.of();
		return jdbc.query(con -> {
			var ps = con.prepareStatement("""
					SELECT s.daily_id, s.source_type, s.source_id, s.related_id, s.origin, p.direction, p.source, p.occurred_at, lr.kind
					FROM attendance_daily_sources s
					LEFT JOIN attendance_punches p ON s.source_type = 'PUNCH' AND p.id = s.source_id
					LEFT JOIN leave_requests lr ON s.source_type = 'LEAVE' AND lr.id = s.source_id
					WHERE s.daily_id = ANY (?)
					""");
			ps.setArray(1, con.createArrayOf("uuid", dailyIds.toArray()));
			return ps;
		}, (rs, n) -> new Stored(rs.getObject(1, UUID.class), new Link(rs.getString(2), rs.getObject(3, UUID.class), rs.getObject(4, UUID.class)), rs.getString(5),
				rs.getString(6), rs.getString(7), rs.getObject(8, java.time.OffsetDateTime.class) == null ? null : rs.getObject(8, java.time.OffsetDateTime.class).toInstant(), rs.getString(9)));
	}
}
