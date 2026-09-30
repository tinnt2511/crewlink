package vn.crewlink.graph.internal;

import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.Values;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.organization.WorkSiteChanged;

/**
 * Đồng bộ OrgUnit và WorkSite sang Neo4j: MERGE node OrgUnit / WorkSite và
 * quan hệ [:PARENT_OF], [:LOCATED_AT] idempotent.
 */
@Component
class OrgUnitProjector {

	private static final String MERGE_ORG_UNIT = """
			MERGE (o:OrgUnit {id: $orgUnitId})
			ON CREATE SET
			    o.name = $name,
			    o.code = $code,
			    o.tenantId = $tenantId,
			    o.effectiveFrom = $effectiveFrom,
			    o.effectiveTo = $effectiveTo,
			    o.occurredAt = $occurredAt
			ON MATCH SET
			    o.name = CASE WHEN o.occurredAt < $occurredAt THEN $name ELSE o.name END,
			    o.code = CASE WHEN o.occurredAt < $occurredAt THEN $code ELSE o.code END,
			    o.effectiveFrom = CASE WHEN o.occurredAt < $occurredAt THEN $effectiveFrom ELSE o.effectiveFrom END,
			    o.effectiveTo = CASE WHEN o.occurredAt < $occurredAt THEN $effectiveTo ELSE o.effectiveTo END,
			    o.occurredAt = CASE WHEN o.occurredAt < $occurredAt THEN $occurredAt ELSE o.occurredAt END
			""";

	private static final String MERGE_PARENT_OF = """
			MERGE (p:OrgUnit {id: $parentId})
			MERGE (c:OrgUnit {id: $childId})
			MERGE (p)-[r:PARENT_OF]->(c)
			ON CREATE SET r.occurredAt = $occurredAt
			ON MATCH SET r.occurredAt = CASE WHEN r.occurredAt < $occurredAt THEN $occurredAt ELSE r.occurredAt END
			""";

	private static final String DELETE_OLD_PARENT_IF_CHANGED = """
			MATCH (oldP:OrgUnit)-[r:PARENT_OF]->(c:OrgUnit {id: $childId})
			WHERE oldP.id <> $parentId AND r.occurredAt < $occurredAt
			DELETE r
			""";

	private static final String MERGE_WORK_SITE = """
			MERGE (w:WorkSite {id: $workSiteId})
			ON CREATE SET
			    w.name = $name,
			    w.tenantId = $tenantId,
			    w.address = $address,
			    w.lat = $lat,
			    w.lng = $lng,
			    w.radiusM = $radiusM,
			    w.status = $status,
			    w.occurredAt = $occurredAt
			ON MATCH SET
			    w.name = CASE WHEN w.occurredAt < $occurredAt THEN $name ELSE w.name END,
			    w.address = CASE WHEN w.occurredAt < $occurredAt THEN $address ELSE w.address END,
			    w.lat = CASE WHEN w.occurredAt < $occurredAt THEN $lat ELSE w.lat END,
			    w.lng = CASE WHEN w.occurredAt < $occurredAt THEN $lng ELSE w.lng END,
			    w.radiusM = CASE WHEN w.occurredAt < $occurredAt THEN $radiusM ELSE w.radiusM END,
			    w.status = CASE WHEN w.occurredAt < $occurredAt THEN $status ELSE w.status END,
			    w.occurredAt = CASE WHEN w.occurredAt < $occurredAt THEN $occurredAt ELSE w.occurredAt END
			""";

	private final Driver driver;

	OrgUnitProjector(Driver driver) {
		this.driver = driver;
	}

	@ApplicationModuleListener
	void on(OrgUnitChanged event) {
		try (Session session = driver.session()) {
			session.executeWrite(tx -> {
				tx.run(MERGE_ORG_UNIT, Values.parameters(
						"orgUnitId", event.orgUnitId().toString(),
						"name", event.name(),
						"code", event.code(),
						"tenantId", event.tenantId().toString(),
						"effectiveFrom", event.effectiveFrom().toString(),
						"effectiveTo", event.effectiveTo() == null ? null : event.effectiveTo().toString(),
						"occurredAt", event.occurredAt().toString()));

				if (event.parentId() != null) {
					tx.run(DELETE_OLD_PARENT_IF_CHANGED, Values.parameters(
							"childId", event.orgUnitId().toString(),
							"parentId", event.parentId().toString(),
							"occurredAt", event.occurredAt().toString()));

					tx.run(MERGE_PARENT_OF, Values.parameters(
							"parentId", event.parentId().toString(),
							"childId", event.orgUnitId().toString(),
							"occurredAt", event.occurredAt().toString()));
				}

				return null;
			});
		}
	}

	@ApplicationModuleListener
	void on(WorkSiteChanged event) {
		try (Session session = driver.session()) {
			session.executeWrite(tx -> {
				tx.run(MERGE_WORK_SITE, Values.parameters(
						"workSiteId", event.workSiteId().toString(),
						"tenantId", event.tenantId().toString(),
						"name", event.name(),
						"address", event.address(),
						"lat", event.lat() == null ? null : event.lat().doubleValue(),
						"lng", event.lng() == null ? null : event.lng().doubleValue(),
						"radiusM", event.radiusM(),
						"status", event.status(),
						"occurredAt", event.occurredAt().toString()));
				return null;
			});
		}
	}
}
