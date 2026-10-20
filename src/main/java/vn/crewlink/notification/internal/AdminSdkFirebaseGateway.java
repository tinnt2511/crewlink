package vn.crewlink.notification.internal;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.QueryDocumentSnapshot;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.cloud.FirestoreClient;
import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.Message;

/**
 * Ghi Firestore và FCM khi {@code CREWLINK_FIREBASE_ENABLED=true}.
 * Id document mail trùng id message để ghi lại không tạo document thứ hai.
 */
@Component
@ConditionalOnProperty(prefix = "crewlink.firebase", name = "enabled", havingValue = "true")
class AdminSdkFirebaseGateway implements FirebaseGateway {

	private final FirebaseProperties properties;
	private final Firestore firestore;
	private final FirebaseApp app;

	AdminSdkFirebaseGateway(FirebaseProperties properties) {
		String json = resolveCredentials(properties);
		this.properties = properties;
		try {
			GoogleCredentials credentials = GoogleCredentials.fromStream(
					new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
			// Transport mặc định của firebase-admin 9.x là Apache HttpClient 5, viết cho 5.3.x. Spring Boot ép lên 5.4+,
			// bản này tự giải nén gzip nên google-http-client giải nén lần hai và báo "Not in GZIP format": FCM vẫn giao
			// tin nhưng mọi lần gửi bị ghi FAILED và không đọc được mã lỗi token chết. NetHttpTransport (java.net) không dính.
			FirebaseOptions options = FirebaseOptions.builder()
					.setCredentials(credentials)
					.setHttpTransport(new NetHttpTransport())
					.build();
			this.app = FirebaseApp.initializeApp(options, "crewlink-notification");
			String database = properties.firestoreDatabase();
			if (database == null || database.isBlank() || "(default)".equals(database)) {
				this.firestore = FirestoreClient.getFirestore(app);
			} else {
				this.firestore = FirestoreClient.getFirestore(app, database);
			}
		} catch (Exception ex) {
			throw new IllegalStateException("Không khởi tạo được Firebase Admin", ex);
		}
	}

	private static String resolveCredentials(FirebaseProperties properties) {
		String file = properties.credentialsFile();
		if (file != null && !file.isBlank()) {
			try {
				return Files.readString(Path.of(file));
			} catch (Exception ex) {
				throw new IllegalStateException("Không đọc được CREWLINK_FIREBASE_CREDENTIALS_FILE: " + file, ex);
			}
		}
		String json = properties.credentialsJson();
		if (json == null || json.isBlank()) {
			throw new IllegalStateException("Thiếu CREWLINK_FIREBASE_CREDENTIALS_FILE hoặc CREWLINK_FIREBASE_CREDENTIALS_JSON");
		}
		return json;
	}

	@Override
	public void createMail(UUID messageId, String to, String subject, String body, String path) {
		String text = appendLink(body, path);
		Map<String, Object> document = new HashMap<>();
		document.put("to", to);
		document.put("message", Map.of("subject", subject, "text", text));
		write(properties.mailCollection(), messageId.toString(), document);
	}

	@Override
	public PushDelivery sendPush(UUID userId, String title, String body, String path) {
		List<String> tokens = tokensOf(userId);
		if (tokens.isEmpty()) {
			return PushDelivery.skippedNoToken();
		}
		String ref = "push/" + UUID.randomUUID();
		try {
			for (String token : tokens) {
				Message.Builder builder = Message.builder()
						.setToken(token)
						.setNotification(com.google.firebase.messaging.Notification.builder()
								.setTitle(title)
								.setBody(body)
								.build());
				if (path != null) {
					builder.putData("path", path);
				}
				FirebaseMessaging.getInstance(app).send(builder.build());
			}
			logTx(userId, "PUSH", "SENT", ref);
			return PushDelivery.sent(ref);
		} catch (Exception ex) {
			logTx(userId, "PUSH", "FAILED", ex.getMessage());
			return PushDelivery.failed(ex.getMessage());
		}
	}

	@Override
	public void sendInAppSignal(UUID userId, UUID historyId, String path) {
		List<String> tokens = tokensOf(userId);
		if (tokens.isEmpty()) {
			return;
		}
		try {
			for (String token : tokens) {
				Message.Builder builder = Message.builder()
						.setToken(token)
						.putData("historyId", historyId.toString());
				if (path != null) {
					builder.putData("path", path);
				}
				FirebaseMessaging.getInstance(app).send(builder.build());
			}
			logTx(userId, "IN_APP", "SENT", historyId.toString());
		} catch (Exception ex) {
			logTx(userId, "IN_APP", "FAILED", ex.getMessage());
			throw new IllegalStateException("Tín hiệu IN_APP lỗi", ex);
		}
	}

	@Override
	public void upsertToken(UUID userId, String token, String userAgent) {
		write(properties.tokenCollection(), token, Map.of(
				"userId", userId.toString(),
				"token", token,
				"userAgent", userAgent == null ? "" : userAgent,
				"updatedAt", Instant.now().toString()));
	}

	@Override
	public void deleteToken(String token) {
		try {
			firestore.collection(properties.tokenCollection()).document(token).delete().get(30, TimeUnit.SECONDS);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Xóa token bị ngắt", ex);
		} catch (ExecutionException | TimeoutException ex) {
			throw new IllegalStateException("Xóa token lỗi", ex);
		}
	}

	private String appendLink(String body, String path) {
		if (path == null || path.isBlank() || properties.webOrigin() == null || properties.webOrigin().isBlank()) {
			return body;
		}
		String origin = properties.webOrigin().endsWith("/")
				? properties.webOrigin().substring(0, properties.webOrigin().length() - 1)
				: properties.webOrigin();
		return body + "\n" + origin + path;
	}

	private List<String> tokensOf(UUID userId) {
		try {
			List<QueryDocumentSnapshot> docs = firestore.collection(properties.tokenCollection())
					.whereEqualTo("userId", userId.toString())
					.get()
					.get(30, TimeUnit.SECONDS)
					.getDocuments();
			return docs.stream().map(doc -> doc.getString("token")).filter(token -> token != null && !token.isBlank()).toList();
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Đọc token bị ngắt", ex);
		} catch (ExecutionException | TimeoutException ex) {
			throw new IllegalStateException("Đọc token lỗi", ex);
		}
	}

	private void write(String collection, String id, Map<String, Object> document) {
		try {
			firestore.collection(collection).document(id).set(document).get(30, TimeUnit.SECONDS);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Ghi Firestore bị ngắt", ex);
		} catch (ExecutionException | TimeoutException ex) {
			Throwable root = ex;
			while (root.getCause() != null && root.getCause() != root) {
				root = root.getCause();
			}
			throw new IllegalStateException("Ghi Firestore lỗi: " + root.getMessage(), ex);
		}
	}

	private void logTx(UUID userId, String channel, String status, String detail) {
		try {
			firestore.collection(properties.txCollection()).add(Map.of(
					"userId", userId.toString(),
					"channel", channel,
					"status", status,
					"detail", detail == null ? "" : detail,
					"at", Instant.now().toString())).get(30, TimeUnit.SECONDS);
		} catch (Exception ignored) {
			// Log provider không được làm fail lần gửi đã có kết quả.
		}
	}
}
