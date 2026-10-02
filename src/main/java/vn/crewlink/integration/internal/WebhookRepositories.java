package vn.crewlink.integration.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface WebhookSubscriptionRepository extends JpaRepository<WebhookSubscription, UUID> {
	List<WebhookSubscription> findByTenantIdAndEventTypeAndEnabledTrue(UUID tenantId, String eventType);
	List<WebhookSubscription> findByTenantId(UUID tenantId);
	Optional<WebhookSubscription> findByIdAndTenantId(UUID id, UUID tenantId);
}
interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {
	List<WebhookDelivery> findBySubscriptionIdOrderByCreatedAtDesc(UUID subscriptionId);
	boolean existsBySubscriptionIdAndEventId(UUID subscriptionId, UUID eventId);
}
