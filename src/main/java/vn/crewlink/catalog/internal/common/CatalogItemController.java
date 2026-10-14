package vn.crewlink.catalog.internal.common;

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
import static vn.crewlink.catalog.CatalogPermissions.CATALOG_READ;
import static vn.crewlink.catalog.CatalogPermissions.CATALOG_WRITE;

@RestController
@RequestMapping("/api/catalog/tenants/{tenantId}/items")
class CatalogItemController {
	private final CatalogItemService service;
	CatalogItemController(CatalogItemService service) { this.service = service; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + CATALOG_READ + "')")
	List<CatalogItemResponse> list(@PathVariable UUID tenantId, @RequestParam(required = false) CatalogKind kind) {
		return service.list(tenantId, kind);
	}
	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + CATALOG_READ + "')")
	CatalogItemResponse get(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.get(tenantId, id); }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + CATALOG_WRITE + "')")
	CatalogItemResponse create(@PathVariable UUID tenantId, @Valid @RequestBody CatalogItemRequest request) {
		return service.create(tenantId, request);
	}
	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + CATALOG_WRITE + "')")
	CatalogItemResponse update(@PathVariable UUID tenantId, @PathVariable UUID id,
			@Valid @RequestBody CatalogItemRequest request) { return service.update(tenantId, id, request); }
}
