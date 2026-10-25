package vn.crewlink.groups.internal;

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
import static vn.crewlink.groups.GroupPermissions.GROUP_CREATE;
import static vn.crewlink.groups.GroupPermissions.GROUP_JOIN;
import static vn.crewlink.groups.GroupPermissions.GROUP_READ;

@RestController
@RequestMapping("/api/groups/tenants/{tenantId}/groups")
class GroupController {
	private final GroupService service;

	GroupController(GroupService service) { this.service = service; }

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + GROUP_CREATE + "')")
	GroupView create(@PathVariable UUID tenantId, @Valid @RequestBody CreateGroupRequest request) {
		return service.create(tenantId, request);
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	List<GroupView> search(@PathVariable UUID tenantId, @RequestParam(required = false) String q) {
		return service.search(tenantId, q);
	}

	@GetMapping("/mine")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	List<GroupView> mine(@PathVariable UUID tenantId) {
		return service.mine(tenantId);
	}

	@GetMapping("/tree")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	List<GroupTreeView> tree(@PathVariable UUID tenantId) {
		return service.tree(tenantId);
	}

	@GetMapping("/{groupId}")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	GroupView get(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		return service.get(tenantId, groupId);
	}

	@PutMapping("/{groupId}")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	GroupView update(@PathVariable UUID tenantId, @PathVariable UUID groupId, @Valid @RequestBody UpdateGroupRequest request) {
		return service.update(tenantId, groupId, request);
	}

	@PutMapping("/{groupId}/parent")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	GroupView move(@PathVariable UUID tenantId, @PathVariable UUID groupId, @RequestBody MoveGroupRequest request) {
		return service.move(tenantId, groupId, request.parentId());
	}

	@DeleteMapping("/{groupId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	void delete(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		service.delete(tenantId, groupId);
	}

	@PostMapping("/{groupId}/join")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	JoinResult join(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		return service.join(tenantId, groupId);
	}

	@GetMapping("/{groupId}/membership")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	MyMembershipView membership(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		return service.myMembership(tenantId, groupId);
	}

	@PostMapping("/{groupId}/members")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	GroupMemberView addMember(@PathVariable UUID tenantId, @PathVariable UUID groupId, @Valid @RequestBody AddMemberRequest request) {
		return service.addMemberDirectly(tenantId, groupId, request.employeeId());
	}

	@GetMapping("/{groupId}/requests")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	List<JoinRequestView> pendingRequests(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		return service.pendingRequests(tenantId, groupId);
	}

	@PutMapping("/{groupId}/requests/{requestId}")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	JoinRequestView review(@PathVariable UUID tenantId, @PathVariable UUID groupId, @PathVariable UUID requestId,
			@Valid @RequestBody ReviewJoinRequest request) {
		return service.review(tenantId, groupId, requestId, request.approve());
	}

	@GetMapping("/{groupId}/members")
	@PreAuthorize("hasAuthority('" + GROUP_READ + "')")
	List<GroupMemberView> members(@PathVariable UUID tenantId, @PathVariable UUID groupId) {
		return service.members(tenantId, groupId);
	}

	@PutMapping("/{groupId}/members/{employeeId}/role")
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	GroupMemberView changeRole(@PathVariable UUID tenantId, @PathVariable UUID groupId, @PathVariable UUID employeeId,
			@Valid @RequestBody ChangeRoleRequest request) {
		return service.changeRole(tenantId, groupId, employeeId, request.role());
	}

	@DeleteMapping("/{groupId}/members/{employeeId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + GROUP_JOIN + "')")
	void removeMember(@PathVariable UUID tenantId, @PathVariable UUID groupId, @PathVariable UUID employeeId) {
		service.removeMember(tenantId, groupId, employeeId);
	}
}
