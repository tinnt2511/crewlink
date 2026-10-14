package vn.crewlink.notification.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface NotificationRepository extends JpaRepository<Notification, UUID> {
	boolean existsByUserIdAndDedupeKey(UUID userId, String dedupeKey);
	Optional<Notification> findByIdAndUserId(UUID id, UUID userId);
	List<Notification> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable page);
	List<Notification> findByUserIdAndReadAtIsNullOrderByCreatedAtDesc(UUID userId, Pageable page);
	long countByUserIdAndReadAtIsNull(UUID userId);
	@Modifying @Query("update Notification n set n.readAt = current_timestamp where n.userId = :userId and n.readAt is null")
	int markAllRead(UUID userId);
}
interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, UUID> {
	List<NotificationDelivery> findByNotificationId(UUID notificationId);
}
interface NotificationPreferenceRepository extends JpaRepository<NotificationPreference, UUID> {
	Optional<NotificationPreference> findByUserId(UUID userId);
}
interface NotificationDeviceRepository extends JpaRepository<NotificationDevice, UUID> {
	List<NotificationDevice> findByUserId(UUID userId);
	Optional<NotificationDevice> findByToken(String token);
	void deleteByUserIdAndToken(UUID userId, String token);
}
