package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.policy.PolicyTargetTypes;
import vn.crewlink.policy.PolicyTypes;

/**
 * Chính sách cụ thể nhất kèm nguồn gốc (cấp nào, đối tượng nào, hiệu lực từ ngày nào, cách bao nhiêu cấp): cá nhân > vị trí >
 * đơn vị gần nhất (đi lên cây tổ chức theo hiệu lực tại ngày đó) > công ty. Dùng bộ phân giải của module {@code policy} trên Postgres.
 */
@Service
class PolicyResolutionService {
	private final PolicyQuery policies;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	PolicyResolutionService(PolicyQuery policies, DataScopeService scopes, EmployeeQuery employees) {
		this.policies = policies; this.scopes = scopes; this.employees = employees;
	}

	PolicyResolution resolve(UUID tenantId, UUID employeeId, String type, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_POLICY_QUERY, tenantId);
		if (!PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc công ty khác");
		return policies.resolve(tenantId, employeeId, type, date).orElseThrow(() -> new NoSuchElementException("Không có chính sách nào áp dụng"));
	}

	/** Số nhân viên ACTIVE theo cấp của chính sách thắng (hoặc chưa có chính sách nào), cùng danh sách người chưa có (tối đa {@value #UNCOVERED_LIMIT}). */
	record PolicyCoverage(String type, LocalDate date, int activeEmployees, Map<String, Integer> byLevel, int uncovered, List<UUID> uncoveredEmployeeIds) {}
	static final int UNCOVERED_LIMIT = 200;

	/** Phủ chính sách một loại tại một ngày, phân giải hàng loạt cho mọi nhân viên ACTIVE. */
	PolicyCoverage coverage(UUID tenantId, String type, LocalDate date) {
		scopes.requireCompany(GraphPermissions.GRAPH_POLICY_QUERY, tenantId);
		if (!PolicyTypes.ALL.contains(type)) throw new IllegalArgumentException("Loại chính sách không hợp lệ");
		List<UUID> active = employees.activeSummaries(tenantId).stream().map(EmployeeQuery.Summary::id).toList();
		Map<UUID, PolicyResolution> resolved = policies.resolveAll(tenantId, active, type, date);
		Map<String, Integer> byLevel = new LinkedHashMap<>();
		for (String level : List.of(PolicyTargetTypes.EMPLOYEE, PolicyTargetTypes.POSITION, PolicyTargetTypes.ORG_UNIT, PolicyTargetTypes.TENANT)) byLevel.put(level, 0);
		List<UUID> uncovered = new ArrayList<>();
		int uncoveredCount = 0;
		for (UUID id : active) {
			PolicyResolution r = resolved.get(id);
			if (r != null) byLevel.merge(r.winner().level(), 1, Integer::sum);
			else { uncoveredCount++; if (uncovered.size() < UNCOVERED_LIMIT) uncovered.add(id); }
		}
		return new PolicyCoverage(type, date, active.size(), byLevel, uncoveredCount, List.copyOf(uncovered));
	}
}
