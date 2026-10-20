package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.organization.WorkSiteChanged;

/**
 * Đồng bộ OrgUnit và WorkSite sang Neo4j: MERGE theo khóa {@code (tenantId, id)} và quan hệ [:PARENT_OF], idempotent.
 * Guard thứ tự dùng {@code at} (epoch nano) như mọi projector khác; node/cạnh chỉ ghi đè khi event mới hơn.
 */
@Component
class OrgUnitProjector {

	private static final String MERGE_ORG_UNIT = """
			MERGE (o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			WITH o WHERE coalesce(o.at, -1) <= $at
			SET o.name = $name, o.code = $code, o.effectiveFrom = $effectiveFrom, o.effectiveTo = $effectiveTo, o.at = $at
			""";

	private static final String MERGE_PARENT_OF = """
			MERGE (p:OrgUnit {tenantId: $tenantId, id: $parentId})
			MERGE (c:OrgUnit {tenantId: $tenantId, id: $childId})
			MERGE (p)-[r:PARENT_OF]->(c)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.at = $at
			""";

	private static final String DELETE_OLD_PARENT_IF_CHANGED = """
			MATCH (oldP:OrgUnit)-[r:PARENT_OF]->(c:OrgUnit {tenantId: $tenantId, id: $childId})
			WHERE oldP.id <> $parentId AND coalesce(r.at, -1) < $at
			DELETE r
			""";

	private static final String MERGE_WORK_SITE = """
			MERGE (w:WorkSite {tenantId: $tenantId, id: $workSiteId})
			WITH w WHERE coalesce(w.at, -1) <= $at
			SET w.name = $name, w.address = $address, w.lat = $lat, w.lng = $lng, w.radiusM = $radiusM,
			    w.status = $status, w.at = $at
			""";

	private final Driver driver;

	OrgUnitProjector(Driver driver) {
		this.driver = driver;
	}

	@ApplicationModuleListener
	void on(OrgUnitChanged event) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
	}

	@ApplicationModuleListener
	void on(WorkSiteChanged event) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
	}

	static void apply(TransactionContext tx, OrgUnitChanged event) {
		String tenant = event.tenantId().toString(), unit = event.orgUnitId().toString();
		long at = GraphKeys.nanos(event.occurredAt());
		GraphKeys.adopt(tx, "OrgUnit", unit, tenant);
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenant); params.put("orgUnitId", unit); params.put("name", event.name());
		params.put("code", event.code()); params.put("effectiveFrom", event.effectiveFrom().toString());
		params.put("effectiveTo", event.effectiveTo() == null ? null : event.effectiveTo().toString()); params.put("at", at);
		tx.run(MERGE_ORG_UNIT, params);
		if (event.parentId() != null) {
			String parent = event.parentId().toString();
			GraphKeys.adopt(tx, "OrgUnit", parent, tenant);
			tx.run(DELETE_OLD_PARENT_IF_CHANGED, Map.of("tenantId", tenant, "childId", unit, "parentId", parent, "at", at));
			tx.run(MERGE_PARENT_OF, Map.of("tenantId", tenant, "parentId", parent, "childId", unit, "at", at));
		}
	}

	static void apply(TransactionContext tx, WorkSiteChanged event) {
		String tenant = event.tenantId().toString(), site = event.workSiteId().toString();
		GraphKeys.adopt(tx, "WorkSite", site, tenant);
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenant); params.put("workSiteId", site); params.put("name", event.name());
		params.put("address", event.address()); params.put("lat", event.lat() == null ? null : event.lat().doubleValue());
		params.put("lng", event.lng() == null ? null : event.lng().doubleValue()); params.put("radiusM", event.radiusM());
		params.put("status", event.status()); params.put("at", GraphKeys.nanos(event.occurredAt()));
		tx.run(MERGE_WORK_SITE, params);
	}
}
