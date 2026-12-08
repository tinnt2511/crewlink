package vn.crewlink.support;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Dữ liệu tổ chức/điều động/nghỉ phép/ủy quyền ghi thẳng vào Postgres cho các test truy vấn cây tổ chức. */
public class OrgFixtures {
	private final JdbcTemplate jdbc;
	public OrgFixtures(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	/** Đơn vị mới với một phiên bản mở từ {@code from}. */
	public UUID unit(UUID tenant, String code, UUID parent, UUID head, LocalDate from) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", id, tenant, code + "-" + id.toString().substring(0, 8));
		version(id, parent, head, "Đơn vị " + code, from, null);
		return id;
	}

	public UUID version(UUID unit, UUID parent, UUID head, String name, LocalDate from, LocalDate to) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from, effective_to) VALUES (?, ?, ?, ?, ?, ?, ?)",
				id, unit, parent, name, head, from, to);
		return id;
	}

	/** Đóng phiên bản đang mở của đơn vị tại {@code to} rồi mở phiên bản mới từ {@code to}. */
	public void reorganize(UUID unit, UUID parent, UUID head, String name, LocalDate to) {
		jdbc.update("UPDATE org_unit_versions SET effective_to = ? WHERE org_unit_id = ? AND effective_to IS NULL", to, unit);
		version(unit, parent, head, name, to, null);
	}

	public UUID assign(UUID tenant, UUID employee, UUID unit, String type, LocalDate from, LocalDate to) {
		UUID level = UUID.randomUUID(), position = UUID.randomUUID(), id = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Nhân viên', 50)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from, effective_to) VALUES (?, ?, ?, ?, ?, ?, ?)",
				id, employee, unit, position, type, from, to);
		return id;
	}

	public void cancelAssignment(UUID assignment) {
		jdbc.update("UPDATE employee_assignments SET status = 'CANCELED', canceled_at = now() WHERE id = ?", assignment);
	}

	public UUID leave(UUID tenant, UUID employee, String kind, LocalDate from, LocalDate to, String status) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, reason, status) VALUES (?, ?, ?, ?, ?, ?, 'test', ?)",
				id, tenant, employee, kind, from, to, status);
		return id;
	}

	public UUID delegation(UUID tenant, UUID principalUser, UUID delegateUser, LocalDate from, LocalDate to) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO approval_delegations (id, tenant_id, principal_user_id, delegate_user_id, effective_from, effective_to) VALUES (?, ?, ?, ?, ?, ?)",
				id, tenant, principalUser, delegateUser, from, to);
		return id;
	}

	public void revokeDelegation(UUID delegation) {
		jdbc.update("UPDATE approval_delegations SET revoked_at = now() WHERE id = ?", delegation);
	}
}
