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

	/** Trưởng đơn vị có hiệu lực theo phiên bản: cạnh theo (trưởng, đơn vị); cùng một người giữ nguyên ngày bắt đầu sớm nhất. */
	private static final String MERGE_MANAGES = """
			MATCH (o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			MERGE (m:Employee {tenantId: $tenantId, id: $headId})
			MERGE (m)-[r:MANAGES]->(o)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.effectiveFrom = CASE WHEN r.effectiveFrom IS NULL OR r.effectiveFrom > $effectiveFrom THEN $effectiveFrom ELSE r.effectiveFrom END,
			    r.effectiveTo = $effectiveTo, r.at = $at
			""";
	/** Khi đổi trưởng, người cũ hết quản lý từ ngày hiệu lực của phiên bản mới (không có event riêng cho việc đóng). */
	private static final String CLOSE_OTHER_MANAGERS = """
			MATCH (m:Employee)-[r:MANAGES]->(o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			WHERE m.id <> $headId AND r.effectiveTo IS NULL AND coalesce(r.at, -1) < $at
			SET r.effectiveTo = $effectiveFrom
			""";

	private final Driver driver;
	private final ScopeCache scopeCache;

	OrgUnitProjector(Driver driver, ScopeCache scopeCache) {
		this.driver = driver;
		this.scopeCache = scopeCache;
	}

	@ApplicationModuleListener
	void on(OrgUnitChanged event) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
		scopeCache.invalidate(event.tenantId()); // sau khi Neo4j đã ghi xong, để request đọc không nạp lại dữ liệu cũ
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
		manages(tx, tenant, unit, event.headEmployeeId() == null ? null : event.headEmployeeId().toString(),
				event.effectiveFrom().toString(), event.effectiveTo() == null ? null : event.effectiveTo().toString(), at);
		if (event.parentId() != null) {
			String parent = event.parentId().toString();
			GraphKeys.adopt(tx, "OrgUnit", parent, tenant);
			tx.run(DELETE_OLD_PARENT_IF_CHANGED, Map.of("tenantId", tenant, "childId", unit, "parentId", parent, "at", at));
			tx.run(MERGE_PARENT_OF, Map.of("tenantId", tenant, "parentId", parent, "childId", unit, "at", at));
		}
	}

	/** Đóng trưởng cũ rồi MERGE trưởng mới; {@code headId == null} nghĩa là đơn vị không còn trưởng từ {@code effectiveFrom}. */
	static void manages(TransactionContext tx, String tenant, String unit, String headId, String effectiveFrom, String effectiveTo, long at) {
		Map<String, Object> p = new HashMap<>();
		p.put("tenantId", tenant); p.put("orgUnitId", unit); p.put("headId", headId == null ? "" : headId);
		p.put("effectiveFrom", effectiveFrom); p.put("effectiveTo", effectiveTo); p.put("at", at);
		tx.run(CLOSE_OTHER_MANAGERS, p);
		if (headId != null) {
			GraphKeys.adopt(tx, "Employee", headId, tenant);
			tx.run(MERGE_MANAGES, p);
			GraphKeys.touchEmployees(tx, tenant, java.util.List.of(headId), at);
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
