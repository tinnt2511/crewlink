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
import static vn.crewlink.graph.GraphPermissions.GRAPH_DEVICE_QUERY;

@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/devices")
class DeviceController {
	private final DeviceQueryService service;
	DeviceController(DeviceQueryService service) { this.service = service; }

	/** Thiết bị chấm cho từ {@code minEmployees} nhân viên trở lên trong một ngày (tối đa 200 dòng, nhiều người nhất trước). */
	@GetMapping("/shared")
	@PreAuthorize("hasAuthority('" + GRAPH_DEVICE_QUERY + "')")
	List<DeviceQueryService.SharedDevice> shared(@PathVariable UUID tenantId, @RequestParam LocalDate date, @RequestParam(defaultValue = "2") int minEmployees) {
		return service.shared(tenantId, date, minEmployees);
	}
}
