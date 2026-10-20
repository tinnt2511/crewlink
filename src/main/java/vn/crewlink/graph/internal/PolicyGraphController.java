package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.policy.PolicyResolution;
import static vn.crewlink.graph.GraphPermissions.GRAPH_POLICY_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/policies")
class PolicyGraphController {
	private final PolicyResolutionService policies;
	PolicyGraphController(PolicyResolutionService policies) { this.policies = policies; }

	/** Chính sách cụ thể nhất kèm nguồn gốc; 404 nếu không có chính sách nào áp dụng. */
	@GetMapping("/resolve")
	@PreAuthorize("hasAuthority('" + GRAPH_POLICY_QUERY + "')")
	PolicyResolution resolve(@PathVariable UUID tenantId, @RequestParam UUID employeeId, @RequestParam String type, @RequestParam(required = false) LocalDate date) {
		return policies.resolve(tenantId, employeeId, type, date == null ? LocalDate.now() : date);
	}
}
