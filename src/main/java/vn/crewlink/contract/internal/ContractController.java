package vn.crewlink.contract.internal;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.multipart.MultipartFile;
import static vn.crewlink.contract.ContractPermissions.CONTRACT_READ;
import static vn.crewlink.contract.ContractPermissions.CONTRACT_WRITE;

@RestController
@RequestMapping("/api/contracts/tenants/{tenantId}")
class ContractController {
	private final ContractService service;
	ContractController(ContractService service) { this.service = service; }
	@GetMapping("/templates")
	@PreAuthorize("hasAuthority('" + CONTRACT_READ + "')")
	List<TemplateView> templates(@PathVariable UUID tenantId) { return service.templates(tenantId); }
	@PostMapping("/templates")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + CONTRACT_WRITE + "')")
	TemplateView addTemplate(@PathVariable UUID tenantId, @Valid @RequestBody TemplateRequest request) {
		return service.addTemplate(tenantId, request);
	}
	@PostMapping(value = "/templates/parse", consumes = "multipart/form-data")
	@PreAuthorize("hasAuthority('" + CONTRACT_WRITE + "')")
	TemplateTextView parseTemplate(@PathVariable UUID tenantId, @RequestPart("file") MultipartFile file) {
		return service.parseTemplate(tenantId, file);
	}
	@PostMapping("/documents")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + CONTRACT_WRITE + "')")
	ContractView create(@PathVariable UUID tenantId, @Valid @RequestBody ContractRequest request) {
		return service.create(tenantId, request);
	}
	@GetMapping("/documents/{id}")
	@PreAuthorize("hasAuthority('" + CONTRACT_READ + "')")
	ContractView get(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.get(tenantId, id); }
	@PostMapping("/documents/{id}/signature-requests")
	@PreAuthorize("hasAuthority('" + CONTRACT_WRITE + "')")
	ContractView requestSignature(@PathVariable UUID tenantId, @PathVariable UUID id,
			@Valid @RequestBody SignerRequest request) {
		return service.requestSignature(tenantId, id, request.signerUserId());
	}
	@PostMapping("/documents/{id}/manual-signature")
	@PreAuthorize("hasAuthority('" + CONTRACT_WRITE + "')")
	ContractView activateManually(@PathVariable UUID tenantId, @PathVariable UUID id) {
		return service.activateManually(tenantId, id);
	}
	@GetMapping("/documents")
	@PreAuthorize("hasAuthority('" + CONTRACT_READ + "')")
	List<ContractView> byEmployee(@PathVariable UUID tenantId, @RequestParam UUID employeeId) {
		return service.byEmployee(tenantId, employeeId);
	}
	@GetMapping("/expiry-alerts")
	@PreAuthorize("hasAuthority('" + CONTRACT_READ + "')")
	List<AlertView> alerts(@PathVariable UUID tenantId) { return service.alerts(tenantId); }
}
