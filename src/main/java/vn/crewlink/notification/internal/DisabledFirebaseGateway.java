package vn.crewlink.notification.internal;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * App và test mặc định không có credential Firebase.
 * Lỗi ghi mail đi vào retry; test success gắn double thay bean này.
 */
@Component
@ConditionalOnProperty(prefix = "crewlink.firebase", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledFirebaseGateway implements FirebaseGateway {

	@Override
	public void createMail(UUID messageId, String to, String subject, String body, String path) {
		throw new IllegalStateException("Firebase đang tắt");
	}

	@Override
	public PushDelivery sendPush(UUID userId, String title, String body, String path) {
		return PushDelivery.failed("Firebase đang tắt");
	}

	@Override
	public void sendInAppSignal(UUID userId, UUID historyId, String path) {
		throw new IllegalStateException("Firebase đang tắt");
	}

	@Override
	public void upsertToken(UUID userId, String token, String userAgent) {
		throw new IllegalStateException("Firebase đang tắt");
	}

	@Override
	public void deleteToken(String token) {
		throw new IllegalStateException("Firebase đang tắt");
	}
}
