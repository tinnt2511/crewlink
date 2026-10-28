package vn.crewlink.employee;

import java.time.LocalDate;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Snapshot PostgreSQL cho module hợp đồng/chấm công, không trả dữ liệu nhạy cảm. */
@Service
@Transactional(readOnly = true)
public class EmployeeQuery {
	public record Summary(UUID id, UUID tenantId, String code, String fullName, LocalDate hiredAt, String status) {}
	public record Assignment(UUID orgUnitId, UUID workSiteId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
	private final JdbcTemplate jdbc;
	public EmployeeQuery(JdbcTemplate jdbc) { this.jdbc = jdbc; }
	public Summary summary(UUID id) {
		return jdbc.query("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE id = ?",
				(rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)), id).stream().findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy nhân viên: " + id));
	}
	/** Danh sách nhân viên đang hoạt động của tenant, dùng cho tác vụ batch như chạy lương. */
	public java.util.List<Summary> activeSummaries(UUID tenantId) {
		return jdbc.query("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE tenant_id = ? AND status = 'ACTIVE'",
				(rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)), tenantId);
	}
	/** Nhân viên có mặt trong kỳ [from, to]: vào làm trước hoặc trong kỳ và chưa nghỉ việc trước đầu kỳ. */
	public java.util.List<Summary> employedBetween(UUID tenantId, LocalDate from, LocalDate to) {
		return jdbc.query("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE tenant_id = ? "
				+ "AND (hired_at IS NULL OR hired_at <= ?) AND ((status = 'ACTIVE' AND (terminated_at IS NULL OR terminated_at >= ?)) "
				+ "OR (terminated_at IS NOT NULL AND terminated_at >= ?))",
				(rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)), tenantId, to, from, from);
	}
	public java.util.Optional<Summary> findByCode(UUID tenantId, String code) {
		return jdbc.query("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE tenant_id = ? AND code = ?",
				(rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
						rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)), tenantId, code).stream().findFirst();
	}
	public java.util.List<Summary> summaries(java.util.Collection<UUID> ids) {
		if (ids.isEmpty()) return java.util.List.of();
		return jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT id, tenant_id, code, full_name, hired_at, status FROM employees WHERE id = ANY (?)");
			ps.setArray(1, con.createArrayOf("uuid", ids.toArray()));
			return ps;
		}, (rs, n) -> new Summary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
				rs.getString(4), rs.getObject(5, LocalDate.class), rs.getString(6)));
	}
	public record Placement(UUID employeeId, UUID orgUnitId, LocalDate effectiveFrom, LocalDate effectiveTo) {}
	/** Điều động của nhân viên tenant giao với khoảng [from, to]; dùng để biết ai thuộc đơn vị nào trong kỳ. */
	public java.util.List<Placement> placements(UUID tenantId, LocalDate from, LocalDate to) {
		return jdbc.query("SELECT a.employee_id, a.org_unit_id, a.effective_from, a.effective_to FROM employee_assignments a "
				+ "JOIN employees e ON e.id = a.employee_id WHERE e.tenant_id = ? AND a.status = 'ACTIVE' AND a.effective_from <= ? "
				+ "AND (a.effective_to IS NULL OR a.effective_to > ?)", (rs, n) -> new Placement(rs.getObject(1, UUID.class),
				rs.getObject(2, UUID.class), rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class)), tenantId, to, from);
	}
	public record PositionInfo(UUID id, UUID tenantId, UUID orgUnitId, String title) {}
	/** Vị trí kèm công ty (suy ra từ đơn vị tổ chức), để module khác kiểm tra vị trí thuộc đúng công ty. */
	public java.util.Optional<PositionInfo> position(UUID positionId) {
		return jdbc.query("SELECT p.id, o.tenant_id, p.org_unit_id, p.title FROM positions p JOIN org_units o ON o.id = p.org_unit_id WHERE p.id = ?",
				(rs, n) -> new PositionInfo(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4)), positionId).stream().findFirst();
	}
	/** Nhân viên đang giữ vị trí tại một ngày. */
	public java.util.Set<UUID> positionHolders(UUID positionId, LocalDate date) {
		return new java.util.HashSet<>(jdbc.queryForList("SELECT DISTINCT employee_id FROM employee_assignments WHERE position_id = ? AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
				UUID.class, positionId, date, date));
	}
	public Assignment assignmentAt(UUID id, LocalDate date) {
		return jdbc.query("SELECT org_unit_id, work_site_id, effective_from, effective_to FROM employee_assignments "
				+ "WHERE employee_id = ? AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
				(rs, n) -> new Assignment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class)), id, date, date)
				.stream().findFirst().orElseThrow(() -> new NoSuchElementException("Nhân viên chưa có điều động hiệu lực"));
	}
	/** Như {@link #assignmentAt} nhưng trả rỗng thay vì ném lỗi, cho nơi gọi trong transaction không được để lỗi làm hỏng transaction ngoài. */
	public java.util.Optional<Assignment> findAssignmentAt(UUID id, LocalDate date) {
		return jdbc.query("SELECT org_unit_id, work_site_id, effective_from, effective_to FROM employee_assignments "
				+ "WHERE employee_id = ? AND status = 'ACTIVE' AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
				(rs, n) -> new Assignment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
						rs.getObject(3, LocalDate.class), rs.getObject(4, LocalDate.class)), id, date, date).stream().findFirst();
	}
	/** Điều động hiệu lực tại một ngày của mọi nhân viên tenant, dùng để gom chi phí lương theo đơn vị/công trình. */
	public java.util.Map<UUID, Assignment> assignmentsAt(UUID tenantId, LocalDate date) {
		java.util.Map<UUID, Assignment> result = new java.util.HashMap<>();
		jdbc.query("SELECT a.employee_id, a.org_unit_id, a.work_site_id, a.effective_from, a.effective_to FROM employee_assignments a "
				+ "JOIN employees e ON e.id = a.employee_id WHERE e.tenant_id = ? AND a.status = 'ACTIVE' AND a.effective_from <= ? "
				+ "AND (a.effective_to IS NULL OR a.effective_to > ?)", rs -> {
			result.put(rs.getObject(1, UUID.class), new Assignment(rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
					rs.getObject(4, LocalDate.class), rs.getObject(5, LocalDate.class)));
		}, tenantId, date, date);
		return result;
	}

	public record EmployeeRef(UUID id, UUID tenantId) {}
	/** Mọi nhân viên (id, tenant) để đối soát read model đồ thị phát hiện node không còn trong Postgres. */
	public java.util.List<EmployeeRef> employeeRefs(UUID tenantId) {
		return jdbc.query("SELECT id, tenant_id FROM employees WHERE tenant_id = ?", (rs, n) -> new EmployeeRef(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)), tenantId);
	}

	public record AssignmentState(UUID assignmentId, UUID tenantId, UUID employeeId, UUID orgUnitId, UUID positionId, UUID workSiteId,
			UUID managerId, String assignmentType, LocalDate effectiveFrom, LocalDate effectiveTo, boolean canceled) {}
	/** Toàn bộ lịch sử điều động, cũ trước mới sau, dạng đầy đủ như {@link EmployeeAssignmentChanged}; dùng đối soát. */
	public java.util.List<AssignmentState> assignmentSnapshot(UUID tenantId) {
		return jdbc.query("SELECT a.id, e.tenant_id, a.employee_id, a.org_unit_id, a.position_id, a.work_site_id, a.manager_id, a.assignment_type, "
				+ "a.effective_from, a.effective_to, a.status = 'CANCELED' FROM employee_assignments a JOIN employees e ON e.id = a.employee_id "
				+ "WHERE e.tenant_id = ? ORDER BY a.effective_from, a.created_at", (rs, n) -> new AssignmentState(rs.getObject(1, UUID.class),
				rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getObject(5, UUID.class),
				rs.getObject(6, UUID.class), rs.getObject(7, UUID.class), rs.getString(8), rs.getObject(9, LocalDate.class),
				rs.getObject(10, LocalDate.class), rs.getBoolean(11)), tenantId);
	}

	/** Vị trí đang giữ tại một ngày (rỗng nếu chưa có điều động hiệu lực). */
	public java.util.Optional<UUID> positionAt(UUID employeeId, LocalDate date) {
		return jdbc.query("SELECT position_id FROM employee_assignments WHERE employee_id = ? AND effective_from <= ? "
				+ "AND status = 'ACTIVE' AND (effective_to IS NULL OR effective_to > ?)", (rs, n) -> rs.getObject(1, UUID.class), employeeId, date, date)
				.stream().findFirst();
	}
	/** Vị trí đang giữ tại một ngày của mọi nhân viên tenant (chỉ gồm người có vị trí), một truy vấn cho cả lô. */
	public java.util.Map<UUID, UUID> positionsAt(UUID tenantId, LocalDate date) {
		java.util.Map<UUID, UUID> result = new java.util.HashMap<>();
		jdbc.query("SELECT a.employee_id, a.position_id FROM employee_assignments a JOIN employees e ON e.id = a.employee_id "
				+ "WHERE e.tenant_id = ? AND a.position_id IS NOT NULL AND a.status = 'ACTIVE' AND a.effective_from <= ? "
				+ "AND (a.effective_to IS NULL OR a.effective_to > ?)", rs -> { result.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)); }, tenantId, date, date);
		return result;
	}
	/** Công ty sở hữu vị trí (qua đơn vị của vị trí); 404 nếu không có. */
	public UUID tenantOfPosition(UUID positionId) {
		return jdbc.query("SELECT u.tenant_id FROM positions p JOIN org_units u ON u.id = p.org_unit_id WHERE p.id = ?",
				(rs, n) -> rs.getObject(1, UUID.class), positionId).stream().findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy vị trí: " + positionId));
	}
}
