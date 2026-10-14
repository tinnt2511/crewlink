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
		String webOrigin
) {
}
