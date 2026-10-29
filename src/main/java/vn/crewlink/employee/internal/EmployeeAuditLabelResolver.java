package vn.crewlink.employee.internal;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditLabelResolver;
import vn.crewlink.employee.EmployeeQuery;

@Component
class EmployeeAuditLabelResolver implements AuditLabelResolver {
	private final EmployeeQuery employees;
	EmployeeAuditLabelResolver(EmployeeQuery employees) { this.employees = employees; }

	@Override public String aggregateType() { return AuditEntityTypes.EMPLOYEE; }

	@Override public Map<UUID, String> labels(UUID tenantId, Collection<UUID> ids) {
		return employees.summaries(ids).stream().filter(e -> tenantId.equals(e.tenantId()))
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, e -> e.code() + " · " + e.fullName()));
	}
}
