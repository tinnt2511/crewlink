package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.neo4j.driver.Record;
import org.springframework.stereotype.Service;
import vn.crewlink.graph.ScopeQuery;

/**
 * Phạm vi theo cây tổ chức bằng một truy vấn Cypher: các đơn vị người này đang quản lý ({@code MANAGES}) trong khoảng ngày
 * → mọi đơn vị cháu ({@code PARENT_OF*0..12}) → nhân viên có điều động ({@code ASSIGNED_TO}) trùng khoảng ngày. Một nhân viên chỉ
 * thuộc phạm vi khi bốn khoảng — ngày cần xem, thời gian quản lý, mọi cạnh cha trên đường từ gốc tới đơn vị của họ và thời gian điều động —
 * cùng giao nhau (nửa mở {@code [from, to)}), nên người điều chuyển tạm chỉ xuất hiện ở đơn vị nhận trong đúng khoảng điều chuyển và người đã chuyển đi biến mất sau ngày chuyển.
 * Cây tổ chức theo đúng ngày: nhân viên của một đơn vị chỉ thuộc phạm vi trong khoảng mà đường cha từ gốc tới đơn vị đó có hiệu lực.
 */
@Service
class ScopeService implements ScopeQuery {
	private static final int MAX_DEPTH_DAYS = 366;
	private static final String SCOPE = """
			MATCH (m:Employee {tenantId: $tenantId, id: $managerId})-[mg:MANAGES]->(root:OrgUnit)
			WHERE mg.effectiveFrom < $toExcl AND (mg.effectiveTo IS NULL OR mg.effectiveTo > $from)
			MATCH path = (root)-[:PARENT_OF*0..12]->(u:OrgUnit)
			MATCH (e:Employee {tenantId: $tenantId})-[a:ASSIGNED_TO]->(u)
			WHERE coalesce(a.canceled, false) = false
			WITH e, mg, a, relationships(path) AS edges
			WITH e, [$from, mg.effectiveFrom, a.effectiveFrom] + [r IN edges | r.effectiveFrom] AS froms,
			     [$toExcl, coalesce(mg.effectiveTo, '9999-12-31'), coalesce(a.effectiveTo, '9999-12-31')] + [r IN edges | coalesce(r.effectiveTo, '9999-12-31')] AS tos
			WITH e, reduce(m = head(froms), x IN froms | CASE WHEN x > m THEN x ELSE m END) AS lo,
			     reduce(m = head(tos), x IN tos | CASE WHEN x < m THEN x ELSE m END) AS hi
			WHERE lo < hi
			RETURN DISTINCT e.id AS id
			""";
	private final Neo4jReader neo4j;
	private final ScopeCache cache;
	ScopeService(Neo4jReader neo4j, ScopeCache cache) { this.neo4j = neo4j; this.cache = cache; }

	@Override
	public Set<UUID> employeesManagedBy(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to) {
		if (from == null || to == null || to.isBefore(from) || from.plusDays(MAX_DEPTH_DAYS).isBefore(to))
			throw new IllegalArgumentException("Khoảng ngày không hợp lệ (tối đa " + (MAX_DEPTH_DAYS + 1) + " ngày)");
		Optional<Set<UUID>> hit = cache.get(tenantId, managerEmployeeId, from, to);
		if (hit.isPresent()) return hit.get();
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenantId.toString()); params.put("managerId", managerEmployeeId.toString());
		params.put("from", from.toString()); params.put("toExcl", to.plusDays(1).toString());
		List<Record> rows = neo4j.read(SCOPE, params);
		Set<UUID> ids = rows.stream().map(r -> UUID.fromString(r.get("id").asString())).collect(Collectors.toUnmodifiableSet());
		cache.put(tenantId, managerEmployeeId, from, to, ids);
		return ids;
	}
}
