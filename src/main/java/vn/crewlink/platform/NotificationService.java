package vn.crewlink.platform;

import java.util.UUID;

/**
 * Cửa gọi thông báo cho mọi module nghiệp vụ.
 * {@link #notify} trả id message. Firebase chạy sau commit nên chưa có kết quả kênh lúc return.
 * Sau khi gửi xong, id này nằm ở {@code notification_history.message_id}.
 */
public interface NotificationService {

	UUID notify(NotificationCommand command);

	void markRead(UUID tenantId, UUID userId, UUID historyId);

	void markAllRead(UUID tenantId, UUID userId);
}
