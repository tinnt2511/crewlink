package vn.crewlink.organization.internal.worksite;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.organization.OrganizationPermissions.WORKSITE_READ;
import static vn.crewlink.organization.OrganizationPermissions.WORKSITE_WRITE;

@RestController
@RequestMapping("/api/organizations/worksites")
class WorkSiteController {

	private final WorkSiteService workSiteService;

	WorkSiteController(WorkSiteService workSiteService) {
		this.workSiteService = workSiteService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + WORKSITE_READ + "')")
	List<WorkSiteResponse> listWorkSites(@RequestParam(required = false) UUID tenantId) {
		return workSiteService.listWorkSites(tenantId);
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + WORKSITE_READ + "')")
	WorkSiteResponse getWorkSite(@PathVariable UUID id) {
		return workSiteService.getWorkSite(id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + WORKSITE_WRITE + "')")
	WorkSiteResponse createWorkSite(@Valid @RequestBody CreateWorkSiteRequest request) {
		return workSiteService.createWorkSite(request);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + WORKSITE_WRITE + "')")
	WorkSiteResponse updateWorkSite(@PathVariable UUID id, @Valid @RequestBody UpdateWorkSiteRequest request) {
		return workSiteService.updateWorkSite(id, request);
	}
}
