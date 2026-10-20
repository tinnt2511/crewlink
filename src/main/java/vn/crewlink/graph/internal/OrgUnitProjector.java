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

	/**
	 * Cây tổ chức theo hiệu lực: mỗi PHIÊN BẢN đơn vị có cạnh cha riêng (khóa {@code versionId}) kèm {@code effectiveFrom/To}; đổi cha đóng cạnh cũ chứ không xóa,
	 * nên tra cứu theo ngày đi đúng cây của ngày đó.
	 */
	private static final String MERGE_PARENT_OF = """
			MERGE (p:OrgUnit {tenantId: $tenantId, id: $parentId})
			MERGE (c:OrgUnit {tenantId: $tenantId, id: $childId})
			MERGE (p)-[r:PARENT_OF {versionId: $versionId}]->(c)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.effectiveFrom = $effectiveFrom, r.effectiveTo = $effectiveTo, r.at = $at
			""";
	/** Phiên bản mới đóng các cạnh cha còn mở bắt đầu trước nó (kể cả khi phiên bản mới không có cha: đơn vị gốc). */
	private static final String CLOSE_PARENTS_BEFORE = """
			MATCH (:OrgUnit)-[r:PARENT_OF]->(c:OrgUnit {tenantId: $tenantId, id: $childId})
			WHERE r.versionId <> $versionId AND r.effectiveTo IS NULL AND r.effectiveFrom < $effectiveFrom
			SET r.effectiveTo = $effectiveFrom
			""";
	/**
	 * Event có thể được xử lý sai thứ tự (phiên bản cũ đến sau phiên bản mới): sau mỗi event, cạnh nào còn mở mà đã có cạnh mới hơn thì được đóng tại ngày bắt đầu
	 * của cạnh mới hơn kế tiếp. {@code %s} là loại cạnh.
	 */
	private static final String NORMALIZE_EDGES = """
			MATCH (c:OrgUnit {tenantId: $tenantId, id: $childId})
			MATCH (c)%s[r:%s]%s(x) WITH c, r ORDER BY r.effectiveFrom DESC, coalesce(r.at, -1) DESC
			WITH c, collect(r) AS edges
			UNWIND range(1, size(edges) - 1) AS i
			WITH edges[i - 1] AS newer, edges[i] AS older WHERE older.effectiveTo IS NULL
			SET older.effectiveTo = newer.effectiveFrom
			""";
	private static final String NORMALIZE_PARENTS = NORMALIZE_EDGES.formatted("<-", "PARENT_OF", "-");
	private static final String NORMALIZE_MANAGERS = NORMALIZE_EDGES.formatted("<-", "MANAGES", "-");

	private static final String MERGE_WORK_SITE = """
			MERGE (w:WorkSite {tenantId: $tenantId, id: $workSiteId})
			WITH w WHERE coalesce(w.at, -1) <= $at
			SET w.name = $name, w.address = $address, w.lat = $lat, w.lng = $lng, w.radiusM = $radiusM,
			    w.status = $status, w.at = $at
			""";

	/** Trưởng đơn vị theo phiên bản: mỗi phiên bản có chỉ định trưởng là một cạnh (khóa {@code versionId}), nên cùng một người làm trưởng hai giai đoạn rời nhau không bị gộp. */
	private static final String MERGE_MANAGES = """
			MATCH (o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			MERGE (m:Employee {tenantId: $tenantId, id: $headId})
			MERGE (m)-[r:MANAGES {versionId: $versionId}]->(o)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.effectiveFrom = $effectiveFrom, r.effectiveTo = $effectiveTo, r.at = $at
			""";
	/** Phiên bản mới đóng các cạnh trưởng còn mở bắt đầu trước nó (kể cả khi phiên bản mới không có trưởng). */
	private static final String CLOSE_MANAGERS_BEFORE = """
			MATCH (:Employee)-[r:MANAGES]->(o:OrgUnit {tenantId: $tenantId, id: $orgUnitId})
			WHERE r.versionId <> $versionId AND r.effectiveTo IS NULL AND r.effectiveFrom < $effectiveFrom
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
		// Event cũ chưa mang versionId: dùng ngày hiệu lực làm khóa phiên bản (mỗi đơn vị chỉ có một phiên bản bắt đầu mỗi ngày).
		String version = event.versionId() == null ? "v:" + event.effectiveFrom() : event.versionId().toString();
		String from = event.effectiveFrom().toString(), to = event.effectiveTo() == null ? null : event.effectiveTo().toString();
		GraphKeys.adopt(tx, "OrgUnit", unit, tenant);
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenant); params.put("orgUnitId", unit); params.put("childId", unit); params.put("name", event.name());
		params.put("code", event.code()); params.put("effectiveFrom", from); params.put("effectiveTo", to); params.put("at", at); params.put("versionId", version);
		tx.run(MERGE_ORG_UNIT, params);
		tx.run(CLOSE_MANAGERS_BEFORE, params);
		if (event.headEmployeeId() != null) {
			String head = event.headEmployeeId().toString();
			GraphKeys.adopt(tx, "Employee", head, tenant);
			params.put("headId", head);
			tx.run(MERGE_MANAGES, params);
			GraphKeys.touchEmployees(tx, tenant, java.util.List.of(head), at);
		}
		tx.run(NORMALIZE_MANAGERS, params);
		tx.run(CLOSE_PARENTS_BEFORE, params);
		if (event.parentId() != null) {
			String parent = event.parentId().toString();
			GraphKeys.adopt(tx, "OrgUnit", parent, tenant);
			params.put("parentId", parent);
			tx.run(MERGE_PARENT_OF, params);
		}
		tx.run(NORMALIZE_PARENTS, params);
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
