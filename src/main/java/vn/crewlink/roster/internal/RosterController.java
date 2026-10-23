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
import vn.crewlink.roster.RosterQuery;
import static vn.crewlink.roster.RosterPermissions.ROSTER_CONFIGURE;
import static vn.crewlink.roster.RosterPermissions.ROSTER_READ;
import static vn.crewlink.roster.RosterPermissions.ROSTER_SWAP;

@RestController
@RequestMapping("/api/roster/tenants/{tenantId}")
class RosterController {
	private final RosterService service;
	private final SwapCycleService swapCycles;
	private final PositionRequirementService positionRequirements;
	RosterController(RosterService service, SwapCycleService swapCycles, PositionRequirementService positionRequirements) { this.service = service; this.swapCycles = swapCycles; this.positionRequirements = positionRequirements; }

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

	@GetMapping("/employees/{employeeId}/skills")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	EmployeeSkillsView skills(@PathVariable UUID tenantId, @PathVariable UUID employeeId) { return positionRequirements.employeeSkills(tenantId, employeeId); }

	@GetMapping("/positions/{positionId}/requirements")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	List<RosterQuery.PositionRequirement> positionRequirements(@PathVariable UUID tenantId, @PathVariable UUID positionId) { return positionRequirements.get(tenantId, positionId); }

	/** Thay toàn bộ kỹ năng tối thiểu của vị trí: {@code {"minLevels": {skillId: level}}}; rỗng = bỏ yêu cầu. */
	@PutMapping("/positions/{positionId}/requirements")
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	List<RosterQuery.PositionRequirement> setPositionRequirements(@PathVariable UUID tenantId, @PathVariable UUID positionId,
			@Valid @RequestBody PositionRequirementsRequest request) { return positionRequirements.replace(tenantId, positionId, request.minLevels()); }

	@PostMapping("/slots")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SlotView addSlot(@PathVariable UUID tenantId, @Valid @RequestBody SlotRequest request) { return service.addSlot(tenantId, request); }

	@PutMapping("/slots/{slotId}/members")
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SlotView setMembers(@PathVariable UUID tenantId, @PathVariable UUID slotId, @Valid @RequestBody SlotMembersRequest request) {
		return service.setSlotMembers(tenantId, slotId, request);
	}

	@PutMapping("/slots/{slotId}/min-members")
	@PreAuthorize("hasAuthority('" + ROSTER_CONFIGURE + "')")
	SlotView setMinMembers(@PathVariable UUID tenantId, @PathVariable UUID slotId, @Valid @RequestBody MinMembersRequest request) {
		return service.setMinMembers(tenantId, slotId, request);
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

	@PostMapping("/swap-cycles/proposals")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ROSTER_SWAP + "')")
	SwapCycleProposalView proposeSwapCycle(@PathVariable UUID tenantId, @Valid @RequestBody SwapCycleProposalRequest request) {
		return swapCycles.propose(tenantId, request);
	}

	@GetMapping("/swap-cycles/proposals")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	List<SwapCycleProposalView> swapCycleProposals(@PathVariable UUID tenantId, @RequestParam(required = false) UUID employeeId) {
		return swapCycles.list(tenantId, employeeId);
	}

	@GetMapping("/swap-cycles/proposals/{proposalId}")
	@PreAuthorize("hasAuthority('" + ROSTER_READ + "')")
	SwapCycleProposalView swapCycleProposal(@PathVariable UUID tenantId, @PathVariable UUID proposalId) {
		return swapCycles.get(tenantId, proposalId);
	}

	@PostMapping("/swap-cycles/proposals/{proposalId}/responses")
	@PreAuthorize("hasAuthority('" + ROSTER_SWAP + "')")
	SwapCycleProposalView respondSwapCycle(@PathVariable UUID tenantId, @PathVariable UUID proposalId,
			@Valid @RequestBody SwapCycleResponseRequest request) {
		return swapCycles.respond(tenantId, proposalId, request);
	}

	@PostMapping("/swap-cycles/proposals/{proposalId}/cancel")
	@PreAuthorize("hasAuthority('" + ROSTER_SWAP + "')")
	SwapCycleProposalView cancelSwapCycle(@PathVariable UUID tenantId, @PathVariable UUID proposalId,
			@RequestParam UUID employeeId) {
		return swapCycles.cancel(tenantId, proposalId, employeeId);
	}
}
