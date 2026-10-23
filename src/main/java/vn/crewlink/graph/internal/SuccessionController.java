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
import static vn.crewlink.graph.GraphPermissions.GRAPH_SCOPE_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/org")
class SuccessionController {
	private final SuccessionService succession;
	SuccessionController(SuccessionService succession) { this.succession = succession; }

	/** Đơn vị không có trưởng, trưởng không còn ACTIVE hoặc sắp vắng, kèm ứng viên kế nhiệm; HR/quản trị, phạm vi công ty. */
	@GetMapping("/succession")
	@PreAuthorize("hasAuthority('" + GRAPH_SCOPE_QUERY + "')")
	List<SuccessionService.SuccessionRisk> succession(@PathVariable UUID tenantId, @RequestParam(required = false) LocalDate date,
			@RequestParam(defaultValue = "30") int leaveWithinDays) {
		return succession.report(tenantId, date == null ? LocalDate.now() : date, leaveWithinDays);
	}
}
