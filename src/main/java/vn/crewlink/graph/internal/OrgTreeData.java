package vn.crewlink.graph.internal;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Ảnh chụp cây tổ chức của một công ty tại một ngày, đọc thẳng từ bảng tổ chức/điều động ở Postgres (nguồn sự thật).
 * Mọi khoảng hiệu lực là nửa mở {@code [from, to)}; điều động đã hủy ({@code status <> 'ACTIVE'}) bị loại.
 */
@Component
class OrgTreeData {
	record Unit(String id, String code, String name) {}
	record Pair(String a, String b) {}

	private final JdbcClient jdbc;
	OrgTreeData(JdbcClient jdbc) { this.jdbc = jdbc; }

	/** Đơn vị có phiên bản hiệu lực tại ngày. */
	List<Unit> units(UUID tenantId, LocalDate date) {
		return jdbc.sql("""
				SELECT o.id, o.code, v.name FROM org_units o JOIN org_unit_versions v ON v.org_unit_id = o.id
				 WHERE o.tenant_id = :tenantId AND v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)
				""").param("tenantId", tenantId).param("date", Date.valueOf(date))
				.query((rs, i) -> new Unit(rs.getString(1), rs.getString(2), rs.getString(3))).list();
	}

	/** (cha, con) theo phiên bản hiệu lực tại ngày. */
	List<Pair> parents(UUID tenantId, LocalDate date) {
		return jdbc.sql("""
				SELECT v.parent_id, v.org_unit_id FROM org_unit_versions v JOIN org_units o ON o.id = v.org_unit_id
				 WHERE o.tenant_id = :tenantId AND v.parent_id IS NOT NULL
				   AND v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)
				""").param("tenantId", tenantId).param("date", Date.valueOf(date))
				.query((rs, i) -> new Pair(rs.getString(1), rs.getString(2))).list();
	}

	/** (đơn vị, trưởng đơn vị) theo phiên bản hiệu lực tại ngày. */
	List<Pair> heads(UUID tenantId, LocalDate date) {
		return jdbc.sql("""
				SELECT v.org_unit_id, v.head_employee_id FROM org_unit_versions v JOIN org_units o ON o.id = v.org_unit_id
				 WHERE o.tenant_id = :tenantId AND v.head_employee_id IS NOT NULL
				   AND v.effective_from <= :date AND (v.effective_to IS NULL OR v.effective_to > :date)
				""").param("tenantId", tenantId).param("date", Date.valueOf(date))
				.query((rs, i) -> new Pair(rs.getString(1), rs.getString(2))).list();
	}

	/** (đơn vị, nhân viên) theo điều động hiệu lực tại ngày. */
	List<Pair> members(UUID tenantId, LocalDate date) {
		return jdbc.sql("""
				SELECT a.org_unit_id, a.employee_id FROM employee_assignments a JOIN employees e ON e.id = a.employee_id
				 WHERE e.tenant_id = :tenantId AND a.status = 'ACTIVE'
				   AND a.effective_from <= :date AND (a.effective_to IS NULL OR a.effective_to > :date)
				""").param("tenantId", tenantId).param("date", Date.valueOf(date))
				.query((rs, i) -> new Pair(rs.getString(1), rs.getString(2))).list();
	}

	/** Kỳ nghỉ vắng mặt đã duyệt giao với [from, to] (đóng hai đầu), mỗi dòng là (nhân viên, từ ngày, đến ngày). */
	record Leave(String employeeId, LocalDate from, LocalDate to) {}
	List<Leave> absences(UUID tenantId, LocalDate from, LocalDate to) {
		return jdbc.sql("""
				SELECT employee_id, start_date, end_date FROM leave_requests
				 WHERE tenant_id = :tenantId AND status = 'APPROVED' AND kind IN (:kinds) AND start_date <= :to AND end_date >= :from
				""").param("tenantId", tenantId).param("kinds", vn.crewlink.leave.LeaveKinds.ABSENCE)
				.param("from", Date.valueOf(from)).param("to", Date.valueOf(to))
				.query((rs, i) -> new Leave(rs.getString(1), rs.getObject(2, LocalDate.class), rs.getObject(3, LocalDate.class))).list();
	}
}
