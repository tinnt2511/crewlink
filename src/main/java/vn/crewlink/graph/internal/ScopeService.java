package vn.crewlink.graph.internal;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import vn.crewlink.graph.ScopeQuery;

/**
 * Phạm vi theo cây tổ chức bằng một CTE đệ quy trên Postgres: các đơn vị người này đang làm trưởng ({@code org_unit_versions.head_employee_id})
 * trong khoảng ngày → mọi đơn vị cháu (theo {@code parent_id} của từng phiên bản, tối đa 12 cấp) → nhân viên có điều động hiệu lực trùng khoảng ngày.
 * Một nhân viên chỉ thuộc phạm vi khi bốn khoảng — ngày cần xem, thời gian làm trưởng, mọi phiên bản cha trên đường từ đơn vị quản lý xuống
 * đơn vị của họ và thời gian điều động — cùng giao nhau (nửa mở {@code [from, to)}), nên người điều chuyển tạm chỉ xuất hiện ở đơn vị nhận
 * trong đúng khoảng điều chuyển và người đã chuyển đi biến mất sau ngày chuyển. Đọc thẳng nguồn sự thật nên không có độ trễ đồng bộ.
 */
@Service
class ScopeService implements ScopeQuery {
	private static final int MAX_DEPTH_DAYS = 366;
	private static final String SCOPE = """
			WITH RECURSIVE tree (unit_id, lo, hi, depth) AS (
			    SELECT v.org_unit_id, GREATEST(v.effective_from, :from), LEAST(COALESCE(v.effective_to, DATE '9999-12-31'), :toExcl), 0
			      FROM org_unit_versions v JOIN org_units o ON o.id = v.org_unit_id
			     WHERE o.tenant_id = :tenantId AND v.head_employee_id = :managerId
			       AND GREATEST(v.effective_from, :from) < LEAST(COALESCE(v.effective_to, DATE '9999-12-31'), :toExcl)
			    UNION ALL
			    SELECT c.org_unit_id, GREATEST(t.lo, c.effective_from), LEAST(t.hi, COALESCE(c.effective_to, DATE '9999-12-31')), t.depth + 1
			      FROM tree t JOIN org_unit_versions c ON c.parent_id = t.unit_id
			     WHERE t.depth < 12
			       AND GREATEST(t.lo, c.effective_from) < LEAST(t.hi, COALESCE(c.effective_to, DATE '9999-12-31'))
			)
			SELECT DISTINCT a.employee_id
			  FROM tree t
			  JOIN employee_assignments a ON a.org_unit_id = t.unit_id AND a.status = 'ACTIVE'
			  JOIN employees e ON e.id = a.employee_id AND e.tenant_id = :tenantId
			 WHERE GREATEST(t.lo, a.effective_from) < LEAST(t.hi, COALESCE(a.effective_to, DATE '9999-12-31'))
			""";
	private final JdbcClient jdbc;
	ScopeService(JdbcClient jdbc) { this.jdbc = jdbc; }

	@Override
	public Set<UUID> employeesManagedBy(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to) {
		if (from == null || to == null || to.isBefore(from) || from.plusDays(MAX_DEPTH_DAYS).isBefore(to))
			throw new IllegalArgumentException("Khoảng ngày không hợp lệ (tối đa " + (MAX_DEPTH_DAYS + 1) + " ngày)");
		List<UUID> ids = jdbc.sql(SCOPE).param("tenantId", tenantId).param("managerId", managerEmployeeId)
				.param("from", Date.valueOf(from)).param("toExcl", Date.valueOf(to.plusDays(1)))
				.query((rs, i) -> rs.getObject(1, UUID.class)).list();
		return ids.stream().collect(Collectors.toUnmodifiableSet());
	}
}
