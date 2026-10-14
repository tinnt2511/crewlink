package vn.crewlink.organization.internal.unit;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_READ;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_WRITE;

@RestController
@RequestMapping("/api/organizations/units")
class OrgUnitController {

	private final OrgUnitService orgUnitService;

	OrgUnitController(OrgUnitService orgUnitService) {
		this.orgUnitService = orgUnitService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "')")
	List<OrgUnitResponse> listOrgUnits(@RequestParam(required = false) UUID tenantId) {
		return orgUnitService.listOrgUnits(tenantId);
	}

	@GetMapping("/tree")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "')")
	List<OrgUnitTreeNode> getTree(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate atDate) {
		return orgUnitService.getTree(tenantId, atDate);
	}

	@GetMapping("/{id}/versions")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "')")
	List<OrgUnitVersionResponse> listVersions(@PathVariable UUID id) {
		return orgUnitService.listVersions(id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ORG_UNIT_WRITE + "')")
	OrgUnitResponse createOrgUnit(@Valid @RequestBody CreateOrgUnitRequest request) {
		return orgUnitService.createOrgUnit(request);
	}

	@PostMapping("/{id}/version")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_WRITE + "')")
	OrgUnitResponse updateVersion(@PathVariable UUID id, @Valid @RequestBody UpdateOrgUnitVersionRequest request) {
		return orgUnitService.updateVersion(id, request);
	}
}
