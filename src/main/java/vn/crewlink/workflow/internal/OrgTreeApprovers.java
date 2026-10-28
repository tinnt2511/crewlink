package vn.crewlink.workflow.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import vn.crewlink.workflow.ApproverResolver;
import vn.crewlink.workflow.ApproverResolver.ResolvedApprover;
import vn.crewlink.workflow.ApproverUnavailableException;

/**
 * Đổi chuỗi người duyệt theo cây tổ chức (theo nhân viên) thành người duyệt theo tài khoản của từng cấp.
 * Cấp nào không có tài khoản ACTIVE, không có quyền duyệt hoặc có ủy quyền không còn hiệu lực trong Postgres thì
 * quay về trưởng đơn vị (nếu hợp lệ) hoặc bị bỏ qua.
 */
@Service
class OrgTreeApprovers {
	record Level(int level, UUID orgUnitId, UUID approverUserId, UUID assigneeUserId, UUID delegationId) {}

	private final ObjectProvider<ApproverResolver> resolver;
	private final JdbcTemplate jdbc;
	private final WorkflowAccess access;
	private final DelegationRepository delegations;
	OrgTreeApprovers(ObjectProvider<ApproverResolver> resolver, JdbcTemplate jdbc, WorkflowAccess access,
			DelegationRepository delegations) {
		this.resolver = resolver; this.jdbc = jdbc; this.access = access; this.delegations = delegations;
	}

	/** @return các cấp theo thứ tự, rỗng nếu không xác định được; ném {@link ApproverUnavailableException} khi đồ thị lỗi */
	List<Level> resolve(UUID tenantId, UUID requesterUserId, UUID subjectEmployeeId, LocalDate date, int levels) {
		ApproverResolver source = resolver.getIfAvailable();
		if (source == null) throw new ApproverUnavailableException("Chưa có nguồn chuỗi người duyệt theo cây tổ chức", null);
		UUID requesterEmployee = subjectEmployeeId != null ? subjectEmployeeId : jdbc.query("SELECT employee_id FROM users WHERE id = ?",
				(rs, n) -> rs.getObject(1, UUID.class), requesterUserId).stream().findFirst().orElse(null);
		if (requesterEmployee == null) return List.of();
		UUID subjectUser = subjectEmployeeId == null ? null : userOfEmployee(subjectEmployeeId);
		List<ResolvedApprover> chain = source.resolve(tenantId, requesterEmployee, date, levels);
		Set<UUID> employeeIds = new HashSet<>();
		chain.forEach(r -> { employeeIds.add(r.managerEmployeeId()); employeeIds.add(r.approverEmployeeId()); });
		Map<UUID, UUID> users = activeUsers(employeeIds);

		List<Level> result = new ArrayList<>();
		Set<UUID> used = new HashSet<>();
		for (ResolvedApprover r : chain) {
			UUID principal = users.get(r.managerEmployeeId());
			if (principal == null || principal.equals(requesterUserId) || principal.equals(subjectUser) || !access.isEligibleApprover(principal, tenantId)) continue;
			UUID assignee = principal, delegation = null;
			if (r.delegated()) {
				UUID delegate = users.get(r.approverEmployeeId());
				var active = delegate == null ? null : delegations.active(tenantId, principal, delegate, date).orElse(null);
				if (active != null && !delegate.equals(requesterUserId) && !delegate.equals(subjectUser) && access.isEligibleApprover(delegate, tenantId)) {
					assignee = delegate; delegation = active.getId();
				}
			}
			if (!used.add(assignee)) continue;
			result.add(new Level(result.size() + 1, r.orgUnitId(), principal, assignee, delegation));
		}
		return result;
	}

	/** Tài khoản đang hoạt động của nhân viên, null nếu nhân viên chưa có tài khoản. */
	UUID userOfEmployee(UUID employeeId) {
		return activeUsers(Set.of(employeeId)).get(employeeId);
	}

	private Map<UUID, UUID> activeUsers(Set<UUID> employeeIds) {
		Map<UUID, UUID> users = new HashMap<>();
		if (employeeIds.isEmpty()) return users;
		jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT employee_id, id FROM users WHERE status = 'ACTIVE' AND employee_id = ANY (?)");
			ps.setArray(1, con.createArrayOf("uuid", employeeIds.toArray()));
			return ps;
		}, rs -> { users.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)); });
		return users;
	}
}
