package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/** Tra thiết bị dùng chung trong một ngày (giờ Việt Nam) trực tiếp từ log chấm công, bỏ log đã bị hủy. */
@Service
class DeviceQueryService {
	static final int MAX_ROWS = 200;
	private static final String SHARED = """
			WITH per AS (
			    SELECT p.device_id, p.employee_id, count(*) AS punches
			      FROM attendance_punches p
			     WHERE p.tenant_id = :tenantId AND p.device_id IS NOT NULL
			       AND (p.occurred_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = :day
			       AND NOT EXISTS (SELECT 1 FROM attendance_punch_voids v WHERE v.punch_id = p.id)
			     GROUP BY p.device_id, p.employee_id
			), dev AS (
			    SELECT device_id, count(*) AS people, sum(punches) AS punches FROM per GROUP BY device_id HAVING count(*) >= :minEmployees
			    ORDER BY count(*) DESC, sum(punches) DESC, device_id LIMIT :limit
			)
			SELECT d.device_id, d.punches, per.employee_id, per.punches AS employee_punches
			  FROM dev d JOIN per ON per.device_id = d.device_id
			 ORDER BY d.people DESC, d.punches DESC, d.device_id, per.employee_id
			""";
	record SharedDevice(String deviceId, List<Person> employees, long punches) {}
	record Person(UUID employeeId, long punches) {}

	private final JdbcClient jdbc;
	private final DataScopeService scopes;
	DeviceQueryService(JdbcClient jdbc, DataScopeService scopes) { this.jdbc = jdbc; this.scopes = scopes; }

	/** Thiết bị mà ít nhất {@code minEmployees} nhân viên đã chấm trong {@code date} (giờ Việt Nam). */
	List<SharedDevice> shared(UUID tenantId, LocalDate date, int minEmployees) {
		scopes.requireCompany(GraphPermissions.GRAPH_DEVICE_QUERY, tenantId);
		if (date == null) throw new IllegalArgumentException("Thiếu ngày");
		if (minEmployees < 2 || minEmployees > 1000) throw new IllegalArgumentException("Số nhân viên tối thiểu phải từ 2 đến 1000");
		Map<String, List<Person>> people = new LinkedHashMap<>();
		Map<String, Long> punches = new LinkedHashMap<>();
		jdbc.sql(SHARED).param("tenantId", tenantId).param("day", java.sql.Date.valueOf(date)).param("minEmployees", (long) minEmployees).param("limit", MAX_ROWS)
				.query((rs, i) -> {
					String device = rs.getString("device_id");
					punches.put(device, rs.getLong("punches"));
					people.computeIfAbsent(device, k -> new ArrayList<>()).add(new Person(rs.getObject("employee_id", UUID.class), rs.getLong("employee_punches")));
					return null;
				}).list();
		List<SharedDevice> out = new ArrayList<>();
		people.forEach((device, list) -> out.add(new SharedDevice(device, list, punches.get(device))));
		return out;
	}
}
