package vn.crewlink.catalog.internal.legal;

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
import vn.crewlink.catalog.LegalParameterView;
import static vn.crewlink.catalog.CatalogPermissions.LEGAL_PARAMETER_READ;
import static vn.crewlink.catalog.CatalogPermissions.LEGAL_PARAMETER_WRITE;

@RestController
@RequestMapping("/api/catalog/tenants/{tenantId}/legal-parameters")
class LegalParameterController {
	private final LegalParameterService service;
	LegalParameterController(LegalParameterService service) { this.service = service; }
	@GetMapping
	@PreAuthorize("hasAuthority('" + LEGAL_PARAMETER_READ + "')")
	List<LegalParameterView> at(@PathVariable UUID tenantId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate atDate) {
		return service.at(tenantId, atDate);
	}
	@GetMapping("/history")
	@PreAuthorize("hasAuthority('" + LEGAL_PARAMETER_READ + "')")
	List<LegalParameterView> history(@PathVariable UUID tenantId) { return service.history(tenantId); }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + LEGAL_PARAMETER_WRITE + "')")
	LegalParameterView create(@PathVariable UUID tenantId, @Valid @RequestBody LegalParameterRequest request) {
		return service.create(tenantId, request);
	}
}
