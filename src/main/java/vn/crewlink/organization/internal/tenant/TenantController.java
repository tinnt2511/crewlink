package vn.crewlink.organization.internal.tenant;

import org.springframework.web.bind.annotation.PutMapping;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_READ;
import static vn.crewlink.organization.OrganizationPermissions.ORG_UNIT_WRITE;

@RestController
@RequestMapping("/api/organizations/tenants")
class TenantController {

	private final TenantService tenantService;

	TenantController(TenantService tenantService) {
		this.tenantService = tenantService;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "')")
	List<TenantResponse> listTenants() {
		return tenantService.listTenants();
	}

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_READ + "')")
	TenantResponse getTenant(@PathVariable UUID id) {
		return tenantService.getTenant(id);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + ORG_UNIT_WRITE + "')")
	TenantResponse updateTenant(@PathVariable UUID id, @Valid @RequestBody UpdateTenantRequest request) {
		return tenantService.updateTenant(id, request);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + ORG_UNIT_WRITE + "')")
	TenantResponse createTenant(@Valid @RequestBody CreateTenantRequest request) {
		return tenantService.createTenant(request);
	}
}
