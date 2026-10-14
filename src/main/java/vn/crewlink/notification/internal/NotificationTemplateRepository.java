package vn.crewlink.notification.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationTemplateRepository extends JpaRepository<NotificationTemplate, UUID> {

	Optional<NotificationTemplate> findByTenantIdAndCodeAndLocaleAndActiveTrue(UUID tenantId, String code, String locale);

	Optional<NotificationTemplate> findByTenantIdIsNullAndCodeAndLocaleAndActiveTrue(String code, String locale);
}
