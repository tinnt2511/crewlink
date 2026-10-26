package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;

/** Tra thiết bị dùng chung từ cạnh gộp theo ngày {@code (:Employee)-[:PUNCHED_AT {day}]->(:Device)}, không đụng cạnh từng lượt. */
@Service
class DeviceQueryService {
	static final int MAX_ROWS = 200;
	private static final String SHARED = """
			MATCH (e:Employee {tenantId: $tenantId})-[a:PUNCHED_AT {day: $day}]->(d:Device {tenantId: $tenantId})
			WITH d, collect({employeeId: e.id, punches: a.count}) AS people, sum(a.count) AS punches
			WHERE size(people) >= $minEmployees
			RETURN d.id AS deviceId, people, punches
			ORDER BY size(people) DESC, punches DESC, deviceId
			LIMIT $limit
			""";
	record SharedDevice(String deviceId, List<Person> employees, long punches) {}
	record Person(UUID employeeId, long punches) {}

	private final Neo4jReader neo4j;
	private final DataScopeService scopes;
	DeviceQueryService(Neo4jReader neo4j, DataScopeService scopes) { this.neo4j = neo4j; this.scopes = scopes; }

	/** Thiết bị mà ít nhất {@code minEmployees} nhân viên đã chấm trong {@code date} (giờ Việt Nam). */
	List<SharedDevice> shared(UUID tenantId, LocalDate date, int minEmployees) {
		scopes.requireCompany(GraphPermissions.GRAPH_DEVICE_QUERY, tenantId);
		if (date == null) throw new IllegalArgumentException("Thiếu ngày");
		if (minEmployees < 2 || minEmployees > 1000) throw new IllegalArgumentException("Số nhân viên tối thiểu phải từ 2 đến 1000");
		return neo4j.read(SHARED, Map.of("tenantId", tenantId.toString(), "day", date.toString(), "minEmployees", minEmployees, "limit", MAX_ROWS)).stream()
				.map(r -> new SharedDevice(r.get("deviceId").asString(), r.get("people").asList(v -> new Person(UUID.fromString(v.get("employeeId").asString()), v.get("punches").asLong())),
						r.get("punches").asLong())).toList();
	}
}
