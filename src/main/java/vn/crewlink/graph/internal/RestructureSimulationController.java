package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_SCOPE_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/org")
class RestructureSimulationController {
	private final RestructureSimulationService simulation;
	RestructureSimulationController(RestructureSimulationService simulation) { this.simulation = simulation; }

	/** Mô phỏng chuyển đơn vị sang đơn vị cha mới ({@code newParentId} bỏ trống = đưa lên gốc). Chỉ đọc; HR/quản trị, phạm vi công ty. */
	@GetMapping("/units/{unitId}/simulate-move")
	@PreAuthorize("hasAuthority('" + GRAPH_SCOPE_QUERY + "')")
	RestructureSimulationService.Simulation simulateMove(@PathVariable UUID tenantId, @PathVariable UUID unitId,
			@RequestParam(required = false) UUID newParentId, @RequestParam(required = false) LocalDate date) {
		return simulation.moveUnit(tenantId, unitId, newParentId, date == null ? LocalDate.now() : date);
	}
}
