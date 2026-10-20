package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_APPROVER_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}")
class ApproverController {
	private final ApproverChainService approvers;
	ApproverController(ApproverChainService approvers) { this.approvers = approvers; }

	@GetMapping("/approvers")
	@PreAuthorize("hasAuthority('" + GRAPH_APPROVER_QUERY + "')")
	ApproverChain approvers(@PathVariable UUID tenantId, @RequestParam UUID employeeId,
			@RequestParam(required = false) LocalDate date, @RequestParam(defaultValue = "3") int levels) {
		return approvers.chain(tenantId, employeeId, date == null ? LocalDate.now() : date, levels);
	}
}
