package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import static vn.crewlink.graph.GraphPermissions.GRAPH_SCOPE_QUERY;
import static vn.crewlink.graph.GraphPermissions.GRAPH_SCOPE_SELF;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/scope")
class ScopeController {
	record ScopeView(UUID managerEmployeeId, LocalDate from, LocalDate to, List<UUID> employeeIds) {}
	private final ScopeService scope;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	ScopeController(ScopeService scope, DataScopeService scopes, EmployeeQuery employees) {
		this.scope = scope; this.scopes = scopes; this.employees = employees;
	}

	/** Phạm vi của một quản lý bất kỳ trong công ty (HR/quản trị). */
	@GetMapping
	@PreAuthorize("hasAuthority('" + GRAPH_SCOPE_QUERY + "')")
	ScopeView of(@PathVariable UUID tenantId, @RequestParam UUID managerEmployeeId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		scopes.requireCompany(GRAPH_SCOPE_QUERY, tenantId);
		if (!employees.summary(managerEmployeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		return view(tenantId, managerEmployeeId, from, to);
	}

	/** Phạm vi của chính người đang đăng nhập (theo nhân viên gắn với tài khoản). */
	@GetMapping("/me")
	@PreAuthorize("hasAuthority('" + GRAPH_SCOPE_SELF + "')")
	ScopeView mine(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		UUID me = scopes.grants(GRAPH_SCOPE_SELF).stream().map(DataScopeService.Grant::employeeId).filter(id -> id != null).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên"));
		if (!employees.summary(me).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc tenant khác");
		return view(tenantId, me, from, to);
	}

	private ScopeView view(UUID tenantId, UUID manager, LocalDate from, LocalDate to) {
		Set<UUID> ids = scope.employeesManagedBy(tenantId, manager, from, to);
		return new ScopeView(manager, from, to, ids.stream().sorted().toList());
	}
}
