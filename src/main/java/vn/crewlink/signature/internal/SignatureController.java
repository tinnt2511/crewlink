package vn.crewlink.signature.internal;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.signature.SignaturePermissions.SIGNATURE_READ;
import static vn.crewlink.signature.SignaturePermissions.SIGNATURE_REQUEST;

@RestController
@RequestMapping("/api/signatures/tenants/{tenantId}/requests")
class SignatureController {
	private final SignatureService service;
	SignatureController(SignatureService service) { this.service = service; }
	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + SIGNATURE_READ + "')")
	SignatureView get(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.get(tenantId, id); }
	@PostMapping("/{id}/poll")
	@PreAuthorize("hasAuthority('" + SIGNATURE_REQUEST + "')")
	SignatureView poll(@PathVariable UUID tenantId, @PathVariable UUID id) { return service.poll(tenantId, id); }
}
