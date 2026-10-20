package vn.crewlink.notification.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "crewlink.firebase")
record FirebaseProperties(
		boolean enabled,
		String credentialsJson,
		/** Path service account JSON (local). Ưu tiên hơn credentialsJson nếu có. */
		String credentialsFile,
		/** Firestore database id; mặc định (default). Một số console tạo tên default. */
		String firestoreDatabase,
		String mailCollection,
		String txCollection,
		String tokenCollection,
		String webOrigin,
		/** Cấu hình Firebase phía trình duyệt (không bí mật), trả cho web qua GET /api/notifications/push-config. */
		Web web
) {

	record Web(String apiKey, String authDomain, String projectId, String storageBucket, String messagingSenderId,
			String appId, String vapidKey) {

		boolean complete() {
			return notBlank(apiKey) && notBlank(projectId) && notBlank(messagingSenderId) && notBlank(appId) && notBlank(vapidKey);
		}

		private static boolean notBlank(String value) {
			return value != null && !value.isBlank();
		}
	}
}
