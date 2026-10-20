package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.employee.EmployeeAssignmentChanged;

/**
 * Đồng bộ điều động nhân viên sang Neo4j: MERGE node Employee/OrgUnit/WorkSite theo {@code (tenantId, id)} và cạnh
 * quan hệ, idempotent theo {@code assignmentId} (mỗi điều động một cạnh, nên quay lại cùng đơn vị sau điều chuyển tạm không ghi đè
 * khoảng hiệu lực cũ) và chống ghi đè sai thứ tự bằng {@code at} (chỉ cập nhật nếu
 * event mới hơn cạnh đã có — xem ADR-006: consumer của outbox event phải idempotent).
 */
@Component
class EmployeeAssignmentProjector {
	private static final Logger log = LoggerFactory.getLogger(EmployeeAssignmentProjector.class);

	private static final String MERGE_ASSIGNED_TO = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			MERGE (e)-[r:ASSIGNED_TO {assignmentId: $assignmentId}]->(o)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.assignmentType = $assignmentType,
			    r.effectiveFrom = $effectiveFrom, r.effectiveTo = $effectiveTo, r.at = $at
			""";

	private static final String MERGE_WORKS_AT = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (w:WorkSite {tenantId: $tenantId, id: $workSiteId})
			MERGE (e)-[r:WORKS_AT]->(w)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.at = $at
			""";

	/** Vị trí đang giữ: một cạnh cho mỗi điều động (khóa assignmentId) để giữ lịch sử, như ASSIGNED_TO. */
	private static final String MERGE_HOLDS = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (pos:Position {tenantId: $tenantId, id: $positionId})
			MERGE (e)-[h:HOLDS {assignmentId: $assignmentId}]->(pos)
			WITH h WHERE coalesce(h.at, -1) <= $at
			SET h.effectiveFrom = $effectiveFrom, h.effectiveTo = $effectiveTo, h.at = $at
			""";
	private static final String CLOSE_OPEN_HOLDS = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})-[h:HOLDS]->(:Position)
			WHERE h.assignmentId <> $assignmentId AND h.effectiveTo IS NULL AND coalesce(h.at, -1) < $at
			SET h.effectiveTo = $effectiveFrom
			""";

	private static final String MERGE_REPORTS_TO = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (m:Employee {tenantId: $tenantId, id: $managerId})
			MERGE (e)-[r:REPORTS_TO]->(m)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.at = $at
			""";

	/** Điều động mới đóng điều động đang mở của nhân viên (service chỉ phát event cho bản ghi mới, không cho bản ghi bị đóng). */
	private static final String CLOSE_OPEN_ASSIGNMENTS = """
			MATCH (e:Employee {tenantId: $tenantId, id: $employeeId})-[r:ASSIGNED_TO]->(:OrgUnit)
			WHERE r.assignmentId <> $assignmentId AND r.effectiveTo IS NULL AND coalesce(r.at, -1) < $at
			SET r.effectiveTo = $effectiveFrom
			""";

	private final Driver driver;
	private final ScopeCache scopeCache;

	EmployeeAssignmentProjector(Driver driver, ScopeCache scopeCache) {
		this.driver = driver;
		this.scopeCache = scopeCache;
	}

	@ApplicationModuleListener
	void on(EmployeeAssignmentChanged event) {
		if (event.tenantId() == null) {
			log.warn("Bỏ qua EmployeeAssignmentChanged {} thiếu tenantId (event cũ); đối soát sẽ sửa", event.assignmentId());
			return;
		}
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
		scopeCache.invalidate(event.tenantId()); // sau khi Neo4j đã ghi xong
	}

	static void apply(TransactionContext tx, EmployeeAssignmentChanged event) {
		String tenant = event.tenantId().toString(), employee = event.employeeId().toString();
		long at = GraphKeys.nanos(event.occurredAt());
		GraphKeys.adopt(tx, "Employee", employee, tenant);
		GraphKeys.adopt(tx, "OrgUnit", event.orgUnitId().toString(), tenant);
		Map<String, Object> assigned = new HashMap<>();
		assigned.put("tenantId", tenant); assigned.put("employeeId", employee); assigned.put("orgUnitId", event.orgUnitId().toString());
		assigned.put("assignmentId", event.assignmentId().toString()); assigned.put("assignmentType", event.assignmentType());
		assigned.put("effectiveFrom", event.effectiveFrom().toString());
		assigned.put("effectiveTo", event.effectiveTo() == null ? null : event.effectiveTo().toString()); assigned.put("at", at);
		tx.run(MERGE_ASSIGNED_TO, assigned);
		tx.run(CLOSE_OPEN_ASSIGNMENTS, assigned);
		if (event.positionId() != null) {
			assigned.put("positionId", event.positionId().toString());
			tx.run(CLOSE_OPEN_HOLDS, assigned);
			tx.run(MERGE_HOLDS, assigned);
		}
		if (event.workSiteId() != null) {
			GraphKeys.adopt(tx, "WorkSite", event.workSiteId().toString(), tenant);
			tx.run(MERGE_WORKS_AT, Map.of("tenantId", tenant, "employeeId", employee, "workSiteId", event.workSiteId().toString(), "at", at));
		}
		if (event.managerId() != null) {
			GraphKeys.adopt(tx, "Employee", event.managerId().toString(), tenant);
			tx.run(MERGE_REPORTS_TO, Map.of("tenantId", tenant, "employeeId", employee, "managerId", event.managerId().toString(), "at", at));
		}
		java.util.List<String> touched = new java.util.ArrayList<>(java.util.List.of(employee));
		if (event.managerId() != null) touched.add(event.managerId().toString());
		GraphKeys.touchEmployees(tx, tenant, touched, at);
	}
}
