package vn.crewlink.events;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Trạng thái sự kiện cho read model đồ thị (module {@code graph}): ai đã nhận tham dự / có mặt bao nhiêu buổi.
 * Chỉ khoá và số đếm, không có tiêu đề, mô tả hay địa điểm. Đọc thẳng bảng bằng JDBC như {@code EmployeeQuery}.
 */
@Service
@Transactional(readOnly = true)
public class EventGraphQuery {
	/** {@code going}: số buổi đã nhận tham dự; {@code checkedIn}: số buổi được điểm danh có mặt. */
	public record Participant(UUID employeeId, int going, int checkedIn) {}
	public record EventGraphState(UUID eventId, UUID groupId, String audience, String type, String status, List<Participant> participants) {}

	private static final String EVENTS = "SELECT id, group_id, audience, type, status FROM calendar_events WHERE tenant_id = ?";
	/** Chỉ người có ít nhất một buổi nhận tham dự hoặc có mặt; "Có thể" và "Không tham dự" không tạo quan hệ. */
	private static final String PARTICIPANTS = """
			SELECT event_id, employee_id,
			       count(*) FILTER (WHERE status = 'GOING') AS going,
			       count(*) FILTER (WHERE checked_in) AS checked_in
			FROM event_rsvps WHERE tenant_id = ? %s
			GROUP BY event_id, employee_id
			HAVING count(*) FILTER (WHERE status = 'GOING' OR checked_in) > 0
			ORDER BY event_id, employee_id
			""";
	private final JdbcTemplate jdbc;

	public EventGraphQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public Optional<EventGraphState> state(UUID tenantId, UUID eventId) {
		return load(tenantId, eventId).stream().findFirst();
	}

	/** Mọi sự kiện của tenant (kể cả đã huỷ, để đồ thị giữ trạng thái huỷ), dùng khi đối soát. */
	public List<EventGraphState> snapshot(UUID tenantId) {
		return load(tenantId, null);
	}

	private List<EventGraphState> load(UUID tenantId, UUID eventId) {
		String filter = eventId == null ? "" : " AND id = ?";
		Object[] args = eventId == null ? new Object[] {tenantId} : new Object[] {tenantId, eventId};
		Map<UUID, Object[]> rows = new LinkedHashMap<>();
		jdbc.query(EVENTS + filter, rs -> {
			rows.put(rs.getObject(1, UUID.class), new Object[] {rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4), rs.getString(5)});
		}, args);
		if (rows.isEmpty()) return List.of();
		Map<UUID, List<Participant>> people = new LinkedHashMap<>();
		jdbc.query(PARTICIPANTS.formatted(eventId == null ? "" : "AND event_id = ?"), rs -> {
			people.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
					.add(new Participant(rs.getObject(2, UUID.class), rs.getInt(3), rs.getInt(4)));
		}, args);
		List<EventGraphState> result = new ArrayList<>();
		rows.forEach((id, r) -> result.add(new EventGraphState(id, (UUID) r[0], (String) r[1], (String) r[2], (String) r[3],
				people.getOrDefault(id, List.of()))));
		return result;
	}
}
