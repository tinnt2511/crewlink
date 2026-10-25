package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.graph.GraphUnavailableException;
import vn.crewlink.graph.ScopeQuery;
import vn.crewlink.iam.ManagedEmployees;
import vn.crewlink.iam.ScopeUnavailableException;

@Component
class GraphManagedEmployees implements ManagedEmployees {
	private final ScopeQuery scope;
	GraphManagedEmployees(ScopeQuery scope) { this.scope = scope; }
	@Override public Set<UUID> of(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to) {
		try { return scope.employeesManagedBy(tenantId, managerEmployeeId, from, to); }
		catch (GraphUnavailableException ex) { throw new ScopeUnavailableException(ex.getMessage(), ex); }
	}
}
