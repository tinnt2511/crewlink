package vn.crewlink.contract.internal;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditLabelResolver;
import vn.crewlink.employee.EmployeeQuery;

@Component
class ContractAuditLabelResolver implements AuditLabelResolver {
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private record Row(UUID id, UUID employeeId, LocalDate from) {}
	private final JdbcTemplate jdbc;
	private final EmployeeQuery employees;
	ContractAuditLabelResolver(JdbcTemplate jdbc, EmployeeQuery employees) { this.jdbc = jdbc; this.employees = employees; }

	@Override public String aggregateType() { return AuditEntityTypes.CONTRACT; }

	@Override public Map<UUID, String> labels(UUID tenantId, Collection<UUID> ids) {
		if (ids.isEmpty()) return Map.of();
		var rows = jdbc.query(con -> {
			var ps = con.prepareStatement("SELECT id, employee_id, effective_from FROM contract_documents WHERE tenant_id = ? AND id = ANY (?)");
			ps.setObject(1, tenantId);
			ps.setArray(2, con.createArrayOf("uuid", ids.toArray()));
			return ps;
		}, (rs, n) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, LocalDate.class)));
		var names = employees.summaries(rows.stream().map(Row::employeeId).collect(Collectors.toSet())).stream()
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, EmployeeQuery.Summary::fullName));
		Map<UUID, String> out = new HashMap<>();
		for (var r : rows) out.put(r.id(), "Hợp đồng từ " + DATE.format(r.from()) + " · " + names.getOrDefault(r.employeeId(), "Nhân viên đã xóa"));
		return out;
	}
}
