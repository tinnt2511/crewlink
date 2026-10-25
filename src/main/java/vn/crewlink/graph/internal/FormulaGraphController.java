package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_PAYROLL_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/payroll")
class FormulaGraphController {
	private final FormulaGraphService formulas;
	FormulaGraphController(FormulaGraphService formulas) { this.formulas = formulas; }

	@GetMapping("/order")
	@PreAuthorize("hasAuthority('" + GRAPH_PAYROLL_QUERY + "')")
	FormulaOrder order(@PathVariable UUID tenantId, @RequestParam(required = false) LocalDate date) {
		return formulas.order(tenantId, date == null ? LocalDate.now() : date);
	}

	@GetMapping("/cycles")
	@PreAuthorize("hasAuthority('" + GRAPH_PAYROLL_QUERY + "')")
	List<FormulaCycle> cycles(@PathVariable UUID tenantId, @RequestParam(required = false) LocalDate date) {
		return formulas.cycles(tenantId, date == null ? LocalDate.now() : date);
	}

	@GetMapping("/impact")
	@PreAuthorize("hasAuthority('" + GRAPH_PAYROLL_QUERY + "')")
	FormulaImpact impact(@PathVariable UUID tenantId, @RequestParam String code, @RequestParam(required = false) LocalDate date) {
		return formulas.impact(tenantId, code, date == null ? LocalDate.now() : date);
	}
}
