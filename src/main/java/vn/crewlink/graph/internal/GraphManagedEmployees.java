package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.graph.ScopeQuery;
import vn.crewlink.iam.ManagedEmployees;

@Component
class GraphManagedEmployees implements ManagedEmployees {
	private final ScopeQuery scope;
	GraphManagedEmployees(ScopeQuery scope) { this.scope = scope; }
	@Override public Set<UUID> of(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to) {
		return scope.employeesManagedBy(tenantId, managerEmployeeId, from, to);
	}
}
