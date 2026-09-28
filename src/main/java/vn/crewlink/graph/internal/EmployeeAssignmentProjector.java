package vn.crewlink.graph.internal;

import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.Values;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.crewlink.employee.EmployeeAssignmentChanged;

/**
 * Đồng bộ điều động nhân viên sang Neo4j: MERGE node Employee/OrgUnit/WorkSite
 * và cạnh quan hệ, idempotent theo (employeeId, orgUnitId) và chống ghi đè
 * sai thứ tự bằng {@code occurredAt} (chỉ cập nhật nếu event mới hơn cạnh đã
 * có — xem ADR-006: consumer của outbox event phải idempotent).
 */
@Component
class EmployeeAssignmentProjector {

	private static final String MERGE_ASSIGNED_TO = """
			MERGE (e:Employee {id: $employeeId})
			MERGE (o:OrgUnit {id: $orgUnitId})
			MERGE (e)-[r:ASSIGNED_TO]->(o)
			ON CREATE SET
			    r.assignmentId = $assignmentId,
			    r.assignmentType = $assignmentType,
			    r.effectiveFrom = $effectiveFrom,
			    r.effectiveTo = $effectiveTo,
			    r.occurredAt = $occurredAt
			ON MATCH SET
			    r.assignmentId = CASE WHEN r.occurredAt < $occurredAt THEN $assignmentId ELSE r.assignmentId END,
			    r.assignmentType = CASE WHEN r.occurredAt < $occurredAt THEN $assignmentType ELSE r.assignmentType END,
			    r.effectiveFrom = CASE WHEN r.occurredAt < $occurredAt THEN $effectiveFrom ELSE r.effectiveFrom END,
			    r.effectiveTo = CASE WHEN r.occurredAt < $occurredAt THEN $effectiveTo ELSE r.effectiveTo END,
			    r.occurredAt = CASE WHEN r.occurredAt < $occurredAt THEN $occurredAt ELSE r.occurredAt END
			""";

	private static final String MERGE_WORKS_AT = """
			MERGE (e:Employee {id: $employeeId})
			MERGE (w:WorkSite {id: $workSiteId})
			MERGE (e)-[r:WORKS_AT]->(w)
			ON CREATE SET r.occurredAt = $occurredAt
			ON MATCH SET r.occurredAt = CASE WHEN r.occurredAt < $occurredAt THEN $occurredAt ELSE r.occurredAt END
			""";

	private static final String MERGE_REPORTS_TO = """
			MERGE (e:Employee {id: $employeeId})
			MERGE (m:Employee {id: $managerId})
			MERGE (e)-[r:REPORTS_TO]->(m)
			ON CREATE SET r.occurredAt = $occurredAt
			ON MATCH SET r.occurredAt = CASE WHEN r.occurredAt < $occurredAt THEN $occurredAt ELSE r.occurredAt END
			""";

	private final Driver driver;

	EmployeeAssignmentProjector(Driver driver) {
		this.driver = driver;
	}

	@ApplicationModuleListener
	void on(EmployeeAssignmentChanged event) {
		try (Session session = driver.session()) {
			session.executeWrite(tx -> {
				tx.run(MERGE_ASSIGNED_TO, Values.parameters(
						"employeeId", event.employeeId().toString(),
						"orgUnitId", event.orgUnitId().toString(),
						"assignmentId", event.assignmentId().toString(),
						"assignmentType", event.assignmentType(),
						"effectiveFrom", event.effectiveFrom().toString(),
						"effectiveTo", event.effectiveTo() == null ? null : event.effectiveTo().toString(),
						"occurredAt", event.occurredAt().toString()));

				if (event.workSiteId() != null) {
					tx.run(MERGE_WORKS_AT, Values.parameters(
							"employeeId", event.employeeId().toString(),
							"workSiteId", event.workSiteId().toString(),
							"occurredAt", event.occurredAt().toString()));
				}

				if (event.managerId() != null) {
					tx.run(MERGE_REPORTS_TO, Values.parameters(
							"employeeId", event.employeeId().toString(),
							"managerId", event.managerId().toString(),
							"occurredAt", event.occurredAt().toString()));
				}

				return null;
			});
		}
	}
}
