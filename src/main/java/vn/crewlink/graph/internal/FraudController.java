package vn.crewlink.graph.internal;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.graph.GraphPermissions.GRAPH_FRAUD_DETECT;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/fraud")
class FraudController {
	private final FraudDetectionService service;
	FraudController(FraudDetectionService service) { this.service = service; }

	/** Chạy phân tích chấm hộ ngay (ngoài lịch 03:00); kết quả xem ở {@code /api/attendance/tenants/{t}/fraud-suspects}. */
	@PostMapping("/detect")
	@PreAuthorize("hasAuthority('" + GRAPH_FRAUD_DETECT + "')")
	FraudDetectionService.Report detect(@PathVariable UUID tenantId) { return service.run(tenantId); }
}
