package vn.crewlink.integration.internal;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendancePunchAccepted;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.integration.IntegrationPermissions;

@Service
class WebhookService {
	private static final String PUNCH_EVENT = "attendance.punch.accepted";
	private final WebhookSubscriptionRepository subscriptions;
	private final WebhookDeliveryRepository deliveries;
	private final WebhookCrypto crypto;
	private final DataScopeService scopes;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final Set<String> allowedHosts;
	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
			.followRedirects(HttpClient.Redirect.NEVER).build();
	WebhookService(WebhookSubscriptionRepository subscriptions, WebhookDeliveryRepository deliveries,
			WebhookCrypto crypto, DataScopeService scopes, AuditTrail audit, JdbcTemplate jdbc,
			@Value("${crewlink.integration.webhook-allowed-hosts:}") String hosts) {
		this.subscriptions = subscriptions; this.deliveries = deliveries; this.crypto = crypto;
		this.scopes = scopes; this.audit = audit; this.jdbc = jdbc;
		this.allowedHosts = Arrays.stream(hosts.split(",")).map(String::trim).filter(s -> !s.isBlank())
				.collect(java.util.stream.Collectors.toUnmodifiableSet());
	}
	record RegisterWebhook(String eventType, String targetUrl) {}
	record RegisteredWebhook(UUID id, String eventType, String targetUrl, String secret) {}
	record WebhookView(UUID id, String eventType, String targetUrl, boolean enabled) {}
	record DeliveryView(UUID id, UUID eventId, String status, int attempts) {}
	@Transactional
	RegisteredWebhook register(UUID tenantId, RegisterWebhook input) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		if (!PUNCH_EVENT.equals(input.eventType())) throw new IllegalArgumentException("Loại sự kiện webhook chưa hỗ trợ");
		URI target = validateTarget(input.targetUrl(), false);
		String secret = crypto.secret();
		WebhookSubscription saved = subscriptions.save(new WebhookSubscription(tenantId, input.eventType(),
				target.toString(), crypto.sha256(secret), crypto.encrypt(secret)));
		audit.record(tenantId, AuditEntityTypes.WEBHOOK_SUBSCRIPTION, saved.getId(), AuditActions.CREATED, Set.of("eventType", "targetUrl"));
		return new RegisteredWebhook(saved.getId(), saved.getEventType(), saved.getTargetUrl(), secret);
	}
	@Transactional(readOnly = true)
	List<WebhookView> list(UUID tenantId) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		return subscriptions.findByTenantId(tenantId).stream()
				.map(s -> new WebhookView(s.getId(), s.getEventType(), s.getTargetUrl(), s.isEnabled())).toList();
	}
	@Transactional
	WebhookView disable(UUID tenantId, UUID id) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		var subscription = subscriptions.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy webhook"));
		subscription.disable();
		audit.record(tenantId, AuditEntityTypes.WEBHOOK_SUBSCRIPTION, id, AuditActions.DISABLED, Set.of("enabled"));
		return new WebhookView(id, subscription.getEventType(), subscription.getTargetUrl(), false);
	}
	@Transactional(readOnly = true)
	List<DeliveryView> deliveryHistory(UUID tenantId, UUID id) {
		scopes.requireCompany(IntegrationPermissions.INTEGRATION_MANAGE, tenantId);
		subscriptions.findByIdAndTenantId(id, tenantId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy webhook"));
		return deliveries.findBySubscriptionIdOrderByCreatedAtDesc(id).stream()
				.map(d -> new DeliveryView(d.getId(), d.getEventId(), d.getStatus(), d.getAttempts())).toList();
	}
	@ApplicationModuleListener
	void punchAccepted(AttendancePunchAccepted event) {
		String payload = "{\"eventId\":\"" + event.punchId() + "\",\"eventType\":\"" + PUNCH_EVENT
				+ "\",\"tenantId\":\"" + event.tenantId() + "\",\"punchId\":\"" + event.punchId()
				+ "\",\"occurredAt\":\"" + event.occurredAt() + "\"}";
		for (var subscription : subscriptions.findByTenantIdAndEventTypeAndEnabledTrue(event.tenantId(), PUNCH_EVENT))
			if (!deliveries.existsBySubscriptionIdAndEventId(subscription.getId(), event.punchId()))
				deliveries.save(new WebhookDelivery(subscription.getId(), event.punchId(), payload));
	}
	@Scheduled(fixedDelayString = "${crewlink.integration.webhook-dispatch-ms:30000}")
	@Transactional
	public void dispatchOne() {
		List<UUID> due = jdbc.query("SELECT id FROM webhook_deliveries WHERE status = 'PENDING' "
				+ "AND next_attempt_at <= now() ORDER BY next_attempt_at, id LIMIT 1 FOR UPDATE SKIP LOCKED",
				(rs, n) -> rs.getObject(1, UUID.class));
		if (due.isEmpty()) return;
		WebhookDelivery delivery = deliveries.findById(due.getFirst()).orElseThrow();
		WebhookSubscription subscription = subscriptions.findById(delivery.getSubscriptionId()).orElseThrow();
		if (!subscription.isEnabled()) { delivery.fail("Webhook đã tắt"); return; }
		try {
			URI target = validateTarget(subscription.getTargetUrl(), true);
			var request = HttpRequest.newBuilder(target).timeout(Duration.ofSeconds(5))
					.header("Content-Type", "application/json")
					.header("X-CrewLink-Event-Id", delivery.getEventId().toString())
					.header("X-CrewLink-Signature", "sha256=" + crypto.hmac(crypto.decrypt(subscription.getEncryptedSecret()), delivery.getPayload()))
					.POST(HttpRequest.BodyPublishers.ofString(delivery.getPayload())).build();
			int status = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
			if (status >= 200 && status < 300) delivery.succeed();
			else delivery.fail("HTTP " + status);
		} catch (Exception ex) {
			delivery.fail(ex.getClass().getSimpleName());
		}
	}
	private URI validateTarget(String raw, boolean resolve) {
		if (raw == null || raw.length() > 1000) throw new IllegalArgumentException("URL webhook không hợp lệ");
		try {
			URI uri = URI.create(raw);
			if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
					|| uri.getFragment() != null || uri.getPort() != -1 || !allowedHosts.contains(uri.getHost()))
				throw new IllegalArgumentException("Webhook phải dùng HTTPS trên host được cấu hình");
			if (resolve) for (InetAddress address : InetAddress.getAllByName(uri.getHost()))
				if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
						|| address.isSiteLocalAddress() || address.isMulticastAddress())
					throw new IllegalArgumentException("Webhook không được trỏ vào mạng nội bộ");
			return uri;
		} catch (java.net.UnknownHostException ex) { throw new IllegalArgumentException("Không phân giải được webhook host", ex); }
	}
}
