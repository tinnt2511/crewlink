package vn.crewlink.notification.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationMessageRepository extends JpaRepository<NotificationMessage, UUID> {

	Optional<NotificationMessage> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);
}
