package vn.crewlink.events.internal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.events.EventPermissions.EVENT_READ;

/**
 * Mọi endpoint chỉ cần EVENT_READ ở tầng controller; quyền quản lý (chủ nhóm/quản trị nhóm, hoặc
 * EVENT_COMPANY_MANAGE cho sự kiện toàn công ty) kiểm tra trong service vì phụ thuộc từng sự kiện.
 */
@RestController
@RequestMapping("/api/events/tenants/{tenantId}")
class EventController {
	private final EventService service;

	EventController(EventService service) { this.service = service; }

	@GetMapping("/calendar")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	List<OccurrenceView> myCalendar(@PathVariable UUID tenantId, @RequestParam Instant from,
			@RequestParam Instant to) {
		return service.myCalendar(tenantId, from, to);
	}

	@GetMapping("/groups/{groupId}/calendar")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	List<OccurrenceView> groupCalendar(@PathVariable UUID tenantId, @PathVariable UUID groupId,
			@RequestParam Instant from, @RequestParam Instant to) {
		return service.groupCalendar(tenantId, groupId, from, to);
	}

	@PostMapping("/events")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	EventView create(@PathVariable UUID tenantId, @Valid @RequestBody EventRequest request) {
		return service.create(tenantId, request);
	}

	@GetMapping("/events/{eventId}")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	EventView get(@PathVariable UUID tenantId, @PathVariable UUID eventId) {
		return service.get(tenantId, eventId);
	}

	@PutMapping("/events/{eventId}")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	EventView update(@PathVariable UUID tenantId, @PathVariable UUID eventId, @Valid @RequestBody EventRequest request) {
		return service.update(tenantId, eventId, request);
	}

	@DeleteMapping("/events/{eventId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	void cancel(@PathVariable UUID tenantId, @PathVariable UUID eventId) {
		service.cancel(tenantId, eventId);
	}

	@PutMapping("/events/{eventId}/occurrences")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	void changeOccurrence(@PathVariable UUID tenantId, @PathVariable UUID eventId, @Valid @RequestBody OccurrenceChangeRequest request) {
		service.changeOccurrence(tenantId, eventId, request);
	}

	@PutMapping("/events/{eventId}/rsvp")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	RsvpResult rsvp(@PathVariable UUID tenantId, @PathVariable UUID eventId, @Valid @RequestBody RsvpRequest request) {
		return service.rsvp(tenantId, eventId, request);
	}

	@GetMapping("/events/{eventId}/attendees")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	List<AttendeeView> attendees(@PathVariable UUID tenantId, @PathVariable UUID eventId,
			@RequestParam Instant occurrence) {
		return service.attendees(tenantId, eventId, occurrence);
	}

	@PutMapping("/events/{eventId}/attendance")
	@PreAuthorize("hasAuthority('" + EVENT_READ + "')")
	AttendeeView markAttendance(@PathVariable UUID tenantId, @PathVariable UUID eventId, @Valid @RequestBody AttendanceRequest request) {
		return service.markAttendance(tenantId, eventId, request);
	}
}
