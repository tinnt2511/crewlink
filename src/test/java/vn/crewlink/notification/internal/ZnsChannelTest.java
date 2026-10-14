package vn.crewlink.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ZnsChannelTest {
	@Test void normalizesVietnamesePhoneNumbersToInternationalFormat() {
		assertThat(ZnsChannel.normalizePhone("0901 234 567")).isEqualTo("84901234567");
		assertThat(ZnsChannel.normalizePhone("+84901234567")).isEqualTo("84901234567");
		assertThat(ZnsChannel.normalizePhone("84901234567")).isEqualTo("84901234567");
		assertThat(ZnsChannel.normalizePhone("12345")).isNull();
		assertThat(ZnsChannel.normalizePhone(null)).isNull();
	}

	@Test void sendsTemplateRequestAndTreatsNonZeroErrorAsFailure() throws Exception {
		AtomicReference<String> body = new AtomicReference<>(), token = new AtomicReference<>();
		String[] reply = { "{\"error\":0,\"message\":\"Success\"}" };
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/message/template", exchange -> {
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			token.set(exchange.getRequestHeaders().getFirst("access_token"));
			byte[] out = reply[0].getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, out.length);
			exchange.getResponseBody().write(out); exchange.close();
		});
		server.start();
		try {
			ZnsChannel zns = new ZnsChannel("http://127.0.0.1:" + server.getAddress().getPort() + "/message/template", "tok", "tpl-1");
			assertThat(zns.available()).isTrue();
			var message = new NotificationChannel.Outbound(UUID.randomUUID(), UUID.randomUUID(), "Tiêu đề", "Nội dung", "/leave", null, "0901234567");
			zns.send(message);
			assertThat(token.get()).isEqualTo("tok");
			assertThat(body.get()).contains("\"phone\":\"84901234567\"").contains("\"template_id\":\"tpl-1\"")
					.contains("Tiêu đề").contains(message.notificationId().toString());
			reply[0] = "{\"error\":-118,\"message\":\"template invalid\"}";
			assertThatThrownBy(() -> zns.send(message)).hasMessageContaining("-118");
		} finally { server.stop(0); }
		assertThat(new ZnsChannel("http://x", "", "").available()).isFalse();
	}
}
