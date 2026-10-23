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
import static vn.crewlink.roster.RosterPermissions.ROSTER_READ;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/org")
class PositionCandidateController {
	private final PositionCandidateService candidates;
	PositionCandidateController(PositionCandidateService candidates) { this.candidates = candidates; }

	/** Gợi ý người điều động vào vị trí theo kỹ năng tối thiểu đã khai báo; cần cả GRAPH_SCOPE_QUERY và ROSTER_READ vì kết quả có cấp kỹ năng từng nhân viên; HR/quản trị, phạm vi công ty. */
	@GetMapping("/positions/{positionId}/candidates")
	@PreAuthorize("hasAuthority('" + GRAPH_SCOPE_QUERY + "') and hasAuthority('" + ROSTER_READ + "')")
	PositionCandidateService.Result candidates(@PathVariable UUID tenantId, @PathVariable UUID positionId, @RequestParam(required = false) LocalDate date,
			@RequestParam(defaultValue = "14") int leaveWithinDays, @RequestParam(defaultValue = "10") int limit) {
		return candidates.candidates(tenantId, positionId, date == null ? LocalDate.now() : date, leaveWithinDays, limit);
	}
}
