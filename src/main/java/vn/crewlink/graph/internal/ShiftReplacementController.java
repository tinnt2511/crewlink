package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_RECONCILE;
import static vn.crewlink.graph.GraphPermissions.GRAPH_ROSTER_QUERY;

@RestController
@RequestMapping("/api/graph")
class ShiftReplacementController {
	private final ShiftReplacementService replacements;
	private final SkillRiskService risks;
	private final GraphReconciliationService reconciliation;
	private final SyncLatencyService latency;
	private final vn.crewlink.iam.DataScopeService scopes;
	ShiftReplacementController(ShiftReplacementService replacements, SkillRiskService risks, GraphReconciliationService reconciliation,
			SyncLatencyService latency, vn.crewlink.iam.DataScopeService scopes) {
		this.replacements = replacements; this.risks = risks; this.reconciliation = reconciliation; this.latency = latency; this.scopes = scopes;
	}

	@GetMapping("/tenants/{tenantId}/roster/slots/{slotId}/replacements")
	@PreAuthorize("hasAuthority('" + GRAPH_ROSTER_QUERY + "')")
	ReplacementSuggestion replacements(@PathVariable UUID tenantId, @PathVariable UUID slotId,
			@RequestParam(required = false) UUID absentEmployeeId, @RequestParam(defaultValue = "5") int limit) {
		return replacements.suggest(tenantId, slotId, absentEmployeeId, limit);
	}

	@GetMapping("/tenants/{tenantId}/roster/swap-cycles")
	@PreAuthorize("hasAuthority('" + GRAPH_ROSTER_QUERY + "')")
	List<SwapCycle> cycles(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to,
			@RequestParam(required = false) UUID employeeId, @RequestParam(defaultValue = "4") int maxLength,
			@RequestParam(defaultValue = "20") int limit) {
		return replacements.cycles(tenantId, from, to, employeeId, maxLength, limit);
	}

	@GetMapping("/tenants/{tenantId}/roster/skill-risks")
	@PreAuthorize("hasAuthority('" + GRAPH_ROSTER_QUERY + "')")
	List<SkillRisk> skillRisks(@PathVariable UUID tenantId) { return risks.report(tenantId); }

	/** Gợi ý đào tạo chéo: người chỉ thiếu đúng một cấp ở một kỹ năng để đủ điều kiện một dây chuyền; kỹ năng điểm đơn lẻ xếp trước. */
	@GetMapping("/tenants/{tenantId}/roster/cross-training")
	@PreAuthorize("hasAuthority('" + GRAPH_ROSTER_QUERY + "')")
	List<CrossTrainingSuggestion> crossTraining(@PathVariable UUID tenantId) { return risks.crossTraining(tenantId); }

	@GetMapping("/sync-latency")
	@PreAuthorize("hasAuthority('" + GRAPH_RECONCILE + "')")
	SyncLatencyService.SyncLatency syncLatency(@RequestParam(defaultValue = "60") int minutes) { return latency.latency(minutes); }

	/** Đối soát một công ty (`tenantId`, cần quyền COMPANY của công ty đó) hoặc, khi bỏ trống, mọi công ty tuần tự. */
	@PostMapping("/reconcile")
	@PreAuthorize("hasAuthority('" + GRAPH_RECONCILE + "')")
	ReconcileReport reconcile(@RequestParam(required = false) java.util.UUID tenantId) {
		if (tenantId == null) return reconciliation.reconcileAll();
		scopes.requireCompany(GRAPH_RECONCILE, tenantId);
		return reconciliation.reconcile(tenantId);
	}
}
