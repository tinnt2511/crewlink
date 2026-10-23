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
import static vn.crewlink.graph.GraphPermissions.GRAPH_ROSTER_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/roster")
class ShortageController {
	private final ShortageForecastService forecast;
	ShortageController(ShortageForecastService forecast) { this.forecast = forecast; }

	/** Ô ca (đã đặt số người tối thiểu) đang thiếu người vì có người nghỉ phép đã duyệt hoặc không còn ACTIVE; tối đa 63 ngày. */
	@GetMapping("/shortages")
	@PreAuthorize("hasAuthority('" + GRAPH_ROSTER_QUERY + "')")
	List<ShortageForecastService.Shortage> shortages(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		return forecast.forecast(tenantId, from, to);
	}
}
