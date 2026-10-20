package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_LINEAGE_QUERY;
import static vn.crewlink.graph.GraphPermissions.GRAPH_LINEAGE_SELF;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}")
class LineageController {
	private final PayslipLineageService lineage;
	LineageController(PayslipLineageService lineage) { this.lineage = lineage; }

	/** HR/kiểm toán: cây nguồn gốc của một dòng lương (`depth` 1..3, mặc định 3). */
	@GetMapping("/payslip-lines/{lineId}/lineage")
	@PreAuthorize("hasAuthority('" + GRAPH_LINEAGE_QUERY + "')")
	PayslipLineLineage lineage(@PathVariable UUID tenantId, @PathVariable UUID lineId, @RequestParam(defaultValue = "3") int depth) {
		return lineage.lineage(tenantId, lineId, depth, false);
	}

	/** Nhân viên: "Vì sao?" cho dòng lương của chính mình. */
	@GetMapping("/me/payslip-lines/{lineId}/lineage")
	@PreAuthorize("hasAuthority('" + GRAPH_LINEAGE_SELF + "')")
	PayslipLineLineage mine(@PathVariable UUID tenantId, @PathVariable UUID lineId, @RequestParam(defaultValue = "3") int depth) {
		return lineage.lineage(tenantId, lineId, depth, true);
	}

	/** Một chỉnh sửa công (theo `adjustmentId`) hoặc một ngày công ảnh hưởng tới kỳ lương nào. */
	@GetMapping("/attendance/affected-runs")
	@PreAuthorize("hasAuthority('" + GRAPH_LINEAGE_QUERY + "')")
	AffectedRuns affected(@PathVariable UUID tenantId, @RequestParam(required = false) UUID adjustmentId, @RequestParam(required = false) UUID employeeId,
			@RequestParam(required = false) LocalDate date) {
		return lineage.affected(tenantId, employeeId, date, adjustmentId);
	}
}
