package vn.crewlink.notification.internal;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Zalo ZNS gửi theo một mẫu đã được Zalo duyệt (`template-id`) với hai tham số `title` và `content`.
 * Tên tham số phải khớp mẫu của doanh nghiệp; cần đối chiếu tài liệu Zalo và token OA thật trước khi bật production.
 */
@Component
class ZnsChannel implements NotificationChannel {
	private final String endpoint, token, templateId;
	private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
	private final ObjectMapper mapper = new ObjectMapper();
	ZnsChannel(@Value("${crewlink.notification.zns.endpoint:https://business.openapi.zalo.me/message/template}") String endpoint,
			@Value("${crewlink.notification.zns.access-token:}") String token, @Value("${crewlink.notification.zns.template-id:}") String templateId) {
		this.endpoint = endpoint; this.token = token; this.templateId = templateId;
	}
	@Override public String code() { return "ZNS"; }
	@Override public boolean available() { return !token.isBlank() && !templateId.isBlank(); }
	@Override public boolean canReach(Outbound m) { return normalizePhone(m.phone()) != null; }
	/** Zalo yêu cầu số điện thoại dạng quốc tế không dấu cộng, ví dụ 84901234567. */
	static String normalizePhone(String phone) {
		if (phone == null) return null;
		String digits = phone.replaceAll("\\D", "");
		if (digits.startsWith("84") && digits.length() >= 11) return digits;
		if (digits.startsWith("0") && digits.length() >= 10) return "84" + digits.substring(1);
		return null;
	}
	@Override public void send(Outbound m) throws Exception {
		String body = mapper.writeValueAsString(Map.of("phone", normalizePhone(m.phone()), "template_id", templateId,
				"template_data", Map.of("title", m.title(), "content", m.body()), "tracking_id", m.notificationId().toString()));
		HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(10))
				.header("Content-Type", "application/json").header("access_token", token).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
				HttpResponse.BodyHandlers.ofString());
		if (response.statusCode() / 100 != 2) throw new IllegalStateException("ZNS HTTP " + response.statusCode());
		var json = mapper.readTree(response.body());
		if (json.path("error").asInt(-1) != 0) throw new IllegalStateException("ZNS lỗi " + json.path("error").asText() + ": " + json.path("message").asText());
	}
}
