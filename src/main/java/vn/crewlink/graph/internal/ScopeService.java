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
 * thuộc phạm vi khi ba khoảng — ngày cần xem, thời gian quản lý và thời gian điều động — giao nhau (nửa mở {@code [from, to)}),
 * nên người điều chuyển tạm chỉ xuất hiện ở đơn vị nhận trong đúng khoảng điều chuyển và người đã chuyển đi biến mất sau ngày chuyển.
 * Cây tổ chức dùng cây hiện tại (đồ thị không giữ lịch sử {@code PARENT_OF}).
 */
@Service
class ScopeService implements ScopeQuery {
	private static final int MAX_DEPTH_DAYS = 366;
	private static final String SCOPE = """
			MATCH (m:Employee {tenantId: $tenantId, id: $managerId})-[mg:MANAGES]->(root:OrgUnit)
			WHERE mg.effectiveFrom <= $to AND (mg.effectiveTo IS NULL OR mg.effectiveTo > $from)
			MATCH (root)-[:PARENT_OF*0..12]->(u:OrgUnit)
			MATCH (e:Employee {tenantId: $tenantId})-[a:ASSIGNED_TO]->(u)
			WHERE a.effectiveFrom <= $to AND (a.effectiveTo IS NULL OR a.effectiveTo > $from)
			  AND a.effectiveFrom < coalesce(mg.effectiveTo, '9999-12-31') AND coalesce(a.effectiveTo, '9999-12-31') > mg.effectiveFrom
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
		params.put("from", from.toString()); params.put("to", to.toString());
		List<Record> rows = neo4j.read(SCOPE, params);
		Set<UUID> ids = rows.stream().map(r -> UUID.fromString(r.get("id").asString())).collect(Collectors.toUnmodifiableSet());
		cache.put(tenantId, managerEmployeeId, from, to, ids);
		return ids;
	}
}
