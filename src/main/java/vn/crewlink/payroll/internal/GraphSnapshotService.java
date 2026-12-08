package vn.crewlink.payroll.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.payroll.FormulaChanged;
import vn.crewlink.payroll.PayrollGraphSnapshot;

@Service
@Transactional(readOnly = true)
class GraphSnapshotService implements PayrollGraphSnapshot {
	private final PayComponentRepository components;
	private final PayComponentVersionRepository versions;
	private final org.springframework.jdbc.core.JdbcTemplate jdbc;
	GraphSnapshotService(PayComponentRepository components, PayComponentVersionRepository versions, org.springframework.jdbc.core.JdbcTemplate jdbc) {
		this.components = components; this.versions = versions; this.jdbc = jdbc;
	}

	@Override
	public List<FormulaChanged> formulas(UUID tenantId) {
		Map<UUID, PayComponent> byId = new HashMap<>();
		components.findByTenantIdOrderBySortOrderAscCodeAsc(tenantId).forEach(c -> byId.put(c.getId(), c));
		Instant now = Instant.now();
		List<FormulaChanged> events = new ArrayList<>();
		for (PayComponentVersion v : versions.findByTenantIdOrderByComponentIdAscVersionDesc(tenantId)) {
			PayComponent c = byId.get(v.getComponentId());
			if (c == null) continue;
			var variables = Formula.parse(v.getFormula()).variables();
			events.add(new FormulaChanged(tenantId, c.getId(), c.getCode(), c.getName(), c.getKind(), c.getSortOrder(), v.getId(), v.getVersion(),
					v.getFormula(), List.copyOf(variables), variables.stream().filter(PayrollVariables::isSystem).toList(), v.getEffectiveFrom(), v.getEffectiveTo(), now));
		}
		events.sort(java.util.Comparator.comparing((FormulaChanged e) -> e.componentId()).thenComparingInt(FormulaChanged::version));
		return events;
	}
}
