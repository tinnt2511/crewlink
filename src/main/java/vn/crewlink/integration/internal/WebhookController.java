package vn.crewlink.integration.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.integration.IntegrationPermissions.INTEGRATION_MANAGE;

@RestController
@RequestMapping("/api/integrations/tenants/{tenantId}/webhooks")
class WebhookController {
	private final WebhookService service;
	WebhookController(WebhookService service) { this.service = service; }
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + INTEGRATION_MANAGE + "')")
	WebhookService.RegisteredWebhook register(@PathVariable UUID tenantId,
			@RequestBody WebhookService.RegisterWebhook request) { return service.register(tenantId, request); }
	@GetMapping
	@PreAuthorize("hasAuthority('" + INTEGRATION_MANAGE + "')")
	List<WebhookService.WebhookView> list(@PathVariable UUID tenantId) { return service.list(tenantId); }
	@PutMapping("/{id}/disable")
	@PreAuthorize("hasAuthority('" + INTEGRATION_MANAGE + "')")
	WebhookService.WebhookView disable(@PathVariable UUID tenantId, @PathVariable UUID id) {
		return service.disable(tenantId, id);
	}
	@GetMapping("/{id}/deliveries")
	@PreAuthorize("hasAuthority('" + INTEGRATION_MANAGE + "')")
	List<WebhookService.DeliveryView> deliveries(@PathVariable UUID tenantId, @PathVariable UUID id) {
		return service.deliveryHistory(tenantId, id);
	}
}
