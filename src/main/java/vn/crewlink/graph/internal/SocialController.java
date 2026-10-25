package vn.crewlink.graph.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.iam.DataScopeService;
import static vn.crewlink.events.EventPermissions.EVENT_READ;
import static vn.crewlink.groups.GroupPermissions.GROUP_READ;

/**
 * Gợi ý cho chính người đang đăng nhập (GRP-08, EVT-09). Dùng quyền của module nhóm/sự kiện: ai xem được nhóm thì
 * được gợi ý nhóm, ai xem được lịch thì được gợi ý sự kiện. Không có biến thể "xem gợi ý của người khác".
 */
@RestController
@RequestMapping("/api/graph/tenants/{tenantId}/me")
class SocialController {
	private final SocialService service;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;

	SocialController(SocialService service, DataScopeService scopes, EmployeeQuery employees) {
		this.service = service; this.scopes = scopes; this.employees = employees;
	}

	@GetMapping("/group-suggestions")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	List<GroupSuggestion> groups(@PathVariable UUID tenantId, @RequestParam(defaultValue = "5") int limit) {
		return service.groupSuggestions(tenantId, me(GROUP_READ, tenantId), checked(limit));
	}

	@GetMapping("/event-suggestions")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	List<EventSuggestion> events(@PathVariable UUID tenantId, @RequestParam(defaultValue = "5") int limit) {
		return service.eventSuggestions(tenantId, me(EVENT_READ, tenantId), checked(limit));
	}

	@GetMapping("/co-attendees")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	List<CoAttendee> coAttendees(@PathVariable UUID tenantId, @RequestParam(defaultValue = "8") int limit) {
		return service.coAttendees(tenantId, me(EVENT_READ, tenantId), checked(limit));
	}

	private UUID me(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().map(DataScopeService.Grant::employeeId)
				.filter(id -> id != null && employees.summary(id).tenantId().equals(tenantId)).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên trong tenant"));
	}

	private static int checked(int limit) {
		if (limit < 1 || limit > SocialService.MAX_LIMIT)
			throw new IllegalArgumentException("limit phải từ 1 đến " + SocialService.MAX_LIMIT);
		return limit;
	}
}
