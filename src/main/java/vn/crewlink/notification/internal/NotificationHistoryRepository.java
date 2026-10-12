package vn.crewlink.notification.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface NotificationHistoryRepository extends JpaRepository<NotificationHistory, UUID> {

	Optional<NotificationHistory> findByTenantIdAndIdempotencyKey(UUID tenantId, String idempotencyKey);

	@Query(value = """
			SELECT * FROM notification_history
			WHERE tenant_id = ?1 AND recipient_user_id = ?2
			  AND jsonb_exists(channels_result, 'IN_APP')
			  AND (
			    CAST(?3 AS text) = 'ALL'
			    OR (CAST(?3 AS text) = 'UNREAD' AND read_at IS NULL)
			    OR (CAST(?3 AS text) = 'READ' AND read_at IS NOT NULL)
			  )
			ORDER BY processed_at DESC
			LIMIT ?4 OFFSET ?5
			""", nativeQuery = true)
	List<NotificationHistory> findInboxPage(UUID tenantId, UUID userId, String status, int limit, int offset);

	@Query(value = """
			SELECT count(*) FROM notification_history
			WHERE tenant_id = ?1 AND recipient_user_id = ?2 AND read_at IS NULL
			  AND jsonb_exists(channels_result, 'IN_APP')
			""", nativeQuery = true)
	long countUnread(UUID tenantId, UUID userId);
}
