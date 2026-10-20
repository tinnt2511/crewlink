package vn.crewlink.roster.internal;

import java.time.LocalDate;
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
import static vn.crewlink.roster.RosterPermissions.ROSTER_CONFIGURE;
import static vn.crewlink.roster.RosterPermissions.ROSTER_READ;
import static vn.crewlink.roster.RosterPermissions.ROSTER_SWAP;

@RestController
@RequestMapping("/api/roster/tenants/{tenantId}")
class RosterController {
	private final RosterService service;
	RosterController(RosterService service) { this.service = service; }

	@PostMapping("/skills")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SkillView addSkill(@PathVariable UUID tenantId, @Valid @RequestBody SkillRequest request) { return service.addSkill(tenantId, request); }

	@GetMapping("/skills")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	List<SkillView> skills(@PathVariable UUID tenantId) { return service.skills(tenantId); }

	@PostMapping("/lines")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	LineView addLine(@PathVariable UUID tenantId, @Valid @RequestBody LineRequest request) { return service.addLine(tenantId, request); }

	@GetMapping("/lines")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	List<LineView> lines(@PathVariable UUID tenantId) { return service.lines(tenantId); }

	@PutMapping("/employees/{employeeId}/skills")
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	EmployeeSkillsView setSkills(@PathVariable UUID tenantId, @PathVariable UUID employeeId,
			@Valid @RequestBody EmployeeSkillsRequest request) { return service.setEmployeeSkills(tenantId, employeeId, request); }

	@PostMapping("/slots")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SlotView addSlot(@PathVariable UUID tenantId, @Valid @RequestBody SlotRequest request) { return service.addSlot(tenantId, request); }

	@PutMapping("/slots/{slotId}/members")
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SlotView setMembers(@PathVariable UUID tenantId, @PathVariable UUID slotId, @Valid @RequestBody SlotMembersRequest request) {
		return service.setSlotMembers(tenantId, slotId, request);
	}

	@GetMapping("/slots")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	List<SlotView> slots(@PathVariable UUID tenantId, @RequestParam LocalDate from, @RequestParam LocalDate to) {
		return service.slots(tenantId, from, to);
	}

	@PostMapping("/swap-wants")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_SWAP + "')")
	SwapWantView addSwapWant(@PathVariable UUID tenantId, @Valid @RequestBody SwapWantRequest request) {
		return service.addSwapWant(tenantId, request);
	}

	@DeleteMapping("/swap-wants/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + ROSTER_SWAP + "')")
	void removeSwapWant(@PathVariable UUID tenantId, @PathVariable UUID id) { service.removeSwapWant(tenantId, id); }
}
