package vn.crewlink.notification.internal;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {

	Optional<NotificationPreference> findByTenantIdAndSubjectTypeAndSubjectId(UUID tenantId, String subjectType, UUID subjectId);
}
