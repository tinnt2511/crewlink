package vn.crewlink.notification.internal;

import java.util.UUID;

interface FirebaseGateway {

	void createMail(UUID messageId, String to, String subject, String body, String path);

	PushDelivery sendPush(UUID userId, String title, String body, String path);

	void sendInAppSignal(UUID userId, UUID historyId, String path);

	void upsertToken(UUID userId, String token, String userAgent);

	void deleteToken(String token);

	record PushDelivery(String status, String ref, String error) {

		static PushDelivery skippedNoToken() {
			return new PushDelivery("SKIPPED_NO_TOKEN", null, null);
		}

		static PushDelivery sent(String ref) {
			return new PushDelivery("SENT", ref, null);
		}

		static PushDelivery failed(String error) {
			return new PushDelivery("FAILED", null, error);
		}
	}
}
