package vn.crewlink.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.firebase.FirebaseApp;
import java.security.KeyPairGenerator;
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Chặn hồi quy lỗi "Not in GZIP format": transport mặc định (Apache HttpClient 5.4+ do Spring Boot quản lý)
 * giải nén gzip hai lần, FCM vẫn giao tin nhưng mọi push bị ghi FAILED. Không gọi mạng — chỉ khởi tạo SDK
 * bằng service account giả rồi kiểm transport đã chọn.
 */
class AdminSdkFirebaseGatewayTest {

	@AfterEach
	void deleteApp() {
		FirebaseApp.getApps().stream().filter(app -> app.getName().equals("crewlink-notification")).forEach(FirebaseApp::delete);
	}

	@Test
	void usesJavaNetTransportInsteadOfApacheHttpClient() throws Exception {
		new AdminSdkFirebaseGateway(new FirebaseProperties(true, fakeServiceAccount(), null, "(default)",
				"mail", "notification_tx_logs", "fcm_tokens", "", null));

		assertThat(FirebaseApp.getInstance("crewlink-notification").getOptions().getHttpTransport())
				.isInstanceOf(NetHttpTransport.class);
	}

	private static String fakeServiceAccount() throws Exception {
		var keyPair = KeyPairGenerator.getInstance("RSA");
		keyPair.initialize(2048);
		String pem = "-----BEGIN PRIVATE KEY-----\\n"
				+ Base64.getEncoder().encodeToString(keyPair.generateKeyPair().getPrivate().getEncoded())
				+ "\\n-----END PRIVATE KEY-----\\n";
		return """
				{"type": "service_account", "project_id": "crewlink-test", "private_key_id": "test",
				 "private_key": "%s", "client_email": "test@crewlink-test.iam.gserviceaccount.com",
				 "client_id": "1", "token_uri": "https://oauth2.googleapis.com/token"}
				""".formatted(pem);
	}
}
