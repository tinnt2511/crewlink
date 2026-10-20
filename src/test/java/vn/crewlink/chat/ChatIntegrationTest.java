package vn.crewlink.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.lang.reflect.Type;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Luồng chat end-to-end: JWT thật từ /api/auth/login, dữ liệu kiểm trực tiếp trong Postgres,
 * push đi qua module notification (Awaitility vì listener chạy sau commit), WebSocket STOMP thật.
 */
class ChatIntegrationTest extends AbstractIntegrationTest {

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@LocalServerPort int port;

	private UUID tenant, chatRole, an, binh, cuong;
	private String anToken, binhToken, cuongToken;
	private WebSocketStompClient stompClient;

	@BeforeEach
	void seed() {
		tenant = newTenant();
		chatRole = UUID.randomUUID();
		// Role không có permission nào: chat không phân quyền theo role, chỉ cần đăng nhập.
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, 'Chat test')", chatRole, "CHAT_" + chatRole.toString().replace("-", ""));

		an = newUser(tenant, "Nguyễn Văn An", chatRole);
		binh = newUser(tenant, "Trần Thị Bình", chatRole);
		cuong = newUser(tenant, "Lê Cường", chatRole);
		anToken = login(an);
		binhToken = login(binh);
		cuongToken = login(cuong);

		stompClient = new WebSocketStompClient(new StandardWebSocketClient());
		stompClient.setMessageConverter(new JacksonJsonMessageConverter());
	}

	@AfterEach
	void stopStomp() {
		stompClient.stop();
	}

	@Test
	void restFlowPersistsMessagesReadStateRecallAndPushesThroughNotification() {
		var opened = rest.postForEntity("/api/chat/conversations", auth(anToken, Map.of("otherUserId", binh)), Map.class);
		assertThat(opened.getStatusCode()).as("%s", opened.getBody()).isEqualTo(HttpStatus.OK);
		UUID conversation = UUID.fromString((String) opened.getBody().get("id"));
		assertThat(((Map<?, ?>) opened.getBody().get("otherUser")).get("fullName")).isEqualTo("Trần Thị Bình");
		// Mở lại từ phía Bình ra đúng hội thoại cũ, không tạo cặp mới.
		var reopened = rest.postForEntity("/api/chat/conversations", auth(binhToken, Map.of("otherUserId", an)), Map.class);
		assertThat(reopened.getBody().get("id")).isEqualTo(conversation.toString());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_conversations WHERE id = ?", Integer.class, conversation)).isEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_participants WHERE conversation_id = ?", Integer.class, conversation)).isEqualTo(2);

		var sent = rest.postForEntity(messagesUrl(conversation), auth(anToken, Map.of("content", "Chào Bình, 50% việc xong rồi", "clientMsgId", "tmp-1")), Map.class);
		assertThat(sent.getStatusCode()).as("%s", sent.getBody()).isEqualTo(HttpStatus.CREATED);
		UUID message = UUID.fromString((String) sent.getBody().get("id"));
		assertThat(sent.getBody().get("clientMsgId")).isEqualTo("tmp-1");
		assertThat(sent.getBody().get("recipientId")).isEqualTo(binh.toString());
		assertThat(jdbc.queryForObject("SELECT content FROM chat_messages WHERE id = ?", String.class, message))
				.isEqualTo("Chào Bình, 50% việc xong rồi");
		assertThat(jdbc.queryForObject("SELECT last_message_id FROM chat_conversations WHERE id = ?", UUID.class, conversation)).isEqualTo(message);

		// Push qua module notification: template CHAT_MESSAGE cho Bình, xử lý bất đồng bộ sau commit.
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbc.queryForObject("""
				SELECT (SELECT count(*) FROM notification_message WHERE recipient_user_id = ? AND template_code = 'CHAT_MESSAGE')
				     + (SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = 'CHAT_MESSAGE')
				""", Integer.class, binh, binh)).isEqualTo(1));

		var binhList = rest.exchange("/api/chat/conversations", HttpMethod.GET, auth(binhToken, null), List.class);
		assertThat(binhList.getStatusCode()).isEqualTo(HttpStatus.OK);
		Map<?, ?> row = (Map<?, ?>) binhList.getBody().get(0);
		assertThat(row.get("unreadCount")).isEqualTo(1);
		assertThat(((Map<?, ?>) row.get("lastMessage")).get("id")).isEqualTo(message.toString());

		var history = rest.exchange(messagesUrl(conversation) + "?limit=10", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<?>) history.getBody().get("items")).hasSize(1);
		assertThat(history.getBody().get("nextBefore")).isNull();

		// "%" phải được tìm như ký tự thường chứ không phải wildcard.
		var found = rest.exchange(messagesUrl(conversation) + "/search?q={q}", HttpMethod.GET, auth(binhToken, null), List.class, "50%");
		assertThat(found.getBody()).hasSize(1);
		var notFound = rest.exchange(messagesUrl(conversation) + "/search?q={q}", HttpMethod.GET, auth(binhToken, null), List.class, "5%0");
		assertThat(notFound.getBody()).isEmpty();

		assertThat(rest.postForEntity("/api/chat/conversations/" + conversation + "/read",
				auth(binhToken, Map.of("messageId", message)), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT last_read_message_id FROM chat_participants WHERE conversation_id = ? AND user_id = ?",
				UUID.class, conversation, binh)).isEqualTo(message);
		var afterRead = rest.exchange("/api/chat/conversations", HttpMethod.GET, auth(binhToken, null), List.class);
		assertThat(((Map<?, ?>) afterRead.getBody().get(0)).get("unreadCount")).isEqualTo(0);

		// Chỉ người gửi được thu hồi; người nhận nhận 403.
		assertThat(rest.postForEntity("/api/chat/messages/" + message + "/recall", auth(binhToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		var recalled = rest.postForEntity("/api/chat/messages/" + message + "/recall", auth(anToken, null), Map.class);
		assertThat(recalled.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(recalled.getBody().get("recalled")).isEqualTo(true);
		assertThat(recalled.getBody().get("content")).isNull();
		assertThat(jdbc.queryForMap("SELECT content, recalled_at FROM chat_messages WHERE id = ?", message))
				.containsEntry("content", "").extractingByKey("recalled_at").isNotNull();

		assertThat(rest.postForEntity("/api/chat/conversations/" + conversation + "/hide", auth(binhToken, null), Void.class)
				.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange("/api/chat/conversations", HttpMethod.GET, auth(binhToken, null), List.class).getBody()).isEmpty();
		// Tin mới sau khi ẩn làm hội thoại hiện lại.
		rest.postForEntity(messagesUrl(conversation), auth(anToken, Map.of("content", "Còn đó không?")), Map.class);
		assertThat(rest.exchange("/api/chat/conversations", HttpMethod.GET, auth(binhToken, null), List.class).getBody()).hasSize(1);
	}

	@Test
	void rejectsUnauthenticatedForbiddenInvalidAndUnknown() {
		UUID conversation = UUID.fromString((String) rest.postForEntity("/api/chat/conversations",
				auth(anToken, Map.of("otherUserId", binh)), Map.class).getBody().get("id"));

		// 401: không có token.
		assertThat(rest.getForEntity("/api/chat/conversations", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

		// Không phân quyền: tài khoản không có permission nào vẫn dùng chat bình thường.
		assertThat(rest.exchange("/api/chat/conversations", HttpMethod.GET, auth(cuongToken, null), List.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);

		// 403: nhắn cho tài khoản đã bị khoá.
		UUID locked = newUser(tenant, "Đã Nghỉ Việc", chatRole);
		jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", locked);
		assertThat(rest.postForEntity("/api/chat/conversations", auth(anToken, Map.of("otherUserId", locked)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// 400: tin rỗng, tự nhắn cho mình, id sai định dạng.
		assertThat(rest.postForEntity(messagesUrl(conversation), auth(anToken, Map.of("content", "   ")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.postForEntity("/api/chat/conversations", auth(anToken, Map.of("otherUserId", an)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/chat/conversations/not-a-uuid/messages", HttpMethod.GET, auth(anToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		// 404: hội thoại không tồn tại, người ngoài hội thoại, người nhận không tồn tại hoặc ở công ty khác.
		assertThat(rest.exchange(messagesUrl(UUID.randomUUID()), HttpMethod.GET, auth(anToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(messagesUrl(conversation), HttpMethod.GET, auth(cuongToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.postForEntity("/api/chat/conversations", auth(anToken, Map.of("otherUserId", UUID.randomUUID())), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		UUID outsider = newUser(newTenant(), "Người Công Ty Khác", chatRole);
		assertThat(rest.postForEntity("/api/chat/conversations", auth(anToken, Map.of("otherUserId", outsider)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE conversation_id = ?", Integer.class, conversation)).isZero();
	}

	@Test
	@SuppressWarnings("unchecked")
	void contactsListSameCompanyActiveColleaguesWithAccentInsensitiveSearch() {
		// Phòng ban + chức danh hiện hành của An để danh bạ phân biệt được người trùng tên.
		UUID unit = UUID.randomUUID(), level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", unit, tenant, "U-" + unit);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, name, effective_from) VALUES (?, ?, 'Phòng Kỹ thuật', ?)",
				UUID.randomUUID(), unit, LocalDate.of(2020, 1, 1));
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title) VALUES (?, ?, ?, 'Kỹ sư')", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) "
				+ "SELECT ?, employee_id, ?, ?, 'PRIMARY', ? FROM users WHERE id = ?",
				UUID.randomUUID(), unit, position, LocalDate.of(2024, 1, 1), an);
		UUID disabled = newUser(tenant, "Nguyễn Đã Nghỉ", chatRole);
		jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", disabled);
		UUID outsider = newUser(newTenant(), "Nguyễn Công Ty Khác", chatRole);

		var all = rest.exchange("/api/chat/contacts", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat(all.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Map<String, Object>> items = (List<Map<String, Object>>) all.getBody().get("items");
		// Cùng công ty, còn hoạt động, không gồm chính mình; sắp theo tên.
		assertThat(items).extracting(i -> i.get("fullName")).containsExactly("Lê Cường", "Nguyễn Văn An");
		assertThat(items).extracting(i -> i.get("id")).doesNotContain(binh.toString(), disabled.toString(), outsider.toString());
		assertThat(items.get(1)).containsEntry("orgUnitName", "Phòng Kỹ thuật").containsEntry("positionTitle", "Kỹ sư")
				.doesNotContainKeys("phone", "email");

		// Không dấu / hoa thường vẫn tìm ra "Nguyễn Văn An".
		for (String q : new String[] {"nguyen van", "NGUYỄN", "văn an"}) {
			var found = rest.exchange("/api/chat/contacts?q={q}", HttpMethod.GET, auth(binhToken, null), Map.class, q);
			assertThat((List<Map<String, Object>>) found.getBody().get("items")).as(q)
					.extracting(i -> i.get("id")).containsExactly(an.toString());
		}
		// Ký tự đại diện của LIKE được tìm như chữ thường.
		var wildcard = rest.exchange("/api/chat/contacts?q={q}", HttpMethod.GET, auth(binhToken, null), Map.class, "%");
		assertThat((List<?>) wildcard.getBody().get("items")).isEmpty();

		var firstPage = rest.exchange("/api/chat/contacts?size=1", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat(firstPage.getBody()).containsEntry("hasMore", true).containsEntry("size", 1);
		var lastPage = rest.exchange("/api/chat/contacts?size=1&page=1", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat(lastPage.getBody()).containsEntry("hasMore", false);

		// Người trong danh bạ mở được hội thoại ngay.
		assertThat(rest.postForEntity("/api/chat/conversations", auth(binhToken, Map.of("otherUserId", items.get(0).get("id"))),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);

		assertThat(rest.getForEntity("/api/chat/contacts", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange("/api/chat/contacts?page=-1", HttpMethod.GET, auth(binhToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/chat/contacts?q={q}", HttpMethod.GET, auth(binhToken, null), Map.class, "x".repeat(101))
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};

	@Test
	@SuppressWarnings("unchecked")
	void attachmentsAreStoredPrivatelyAndOnlyParticipantsCanOpenThem() {
		UUID conversation = UUID.fromString((String) rest.postForEntity("/api/chat/conversations",
				auth(anToken, Map.of("otherUserId", binh)), Map.class).getBody().get("id"));

		// Ảnh: nhân viên thường không có STORAGE_WRITE vẫn gửi được, tên tiếng Việt giữ nguyên để hiển thị.
		var image = upload(anToken, conversation, "Ảnh họp.png", PNG, null);
		assertThat(image.getStatusCode()).as("%s", image.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(image.getBody()).containsEntry("type", "IMAGE").containsEntry("content", "");
		assertThat((Map<String, Object>) image.getBody().get("attachment"))
				.containsEntry("fileName", "Ảnh họp.png").containsEntry("contentType", "image/png");
		UUID imageMessage = UUID.fromString((String) image.getBody().get("id"));
		Map<String, Object> stored = jdbc.queryForMap("SELECT f.access_type, f.owner_module, f.owner_record_id, m.file_name "
				+ "FROM chat_messages m JOIN stored_files f ON f.id = m.file_id WHERE m.id = ?", imageMessage);
		assertThat(stored).containsEntry("access_type", "PRIVATE_SIGNED").containsEntry("owner_module", "CHAT")
				.containsEntry("owner_record_id", conversation).containsEntry("file_name", "Ảnh họp.png");

		var pdf = upload(binhToken, conversation, "Báo cáo.pdf", "%PDF-1.4 test".getBytes(), "Xem giúp");
		assertThat(pdf.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(pdf.getBody()).containsEntry("type", "FILE").containsEntry("content", "Xem giúp");

		var history = rest.exchange("/api/chat/conversations/" + conversation + "/messages", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat((List<Map<String, Object>>) history.getBody().get("items")).extracting(i -> i.get("type"))
				.containsExactly("IMAGE", "FILE");

		// Người nhận lấy link có chữ ký rồi tải đúng nội dung.
		var link = rest.exchange("/api/chat/messages/" + imageMessage + "/attachment", HttpMethod.GET, auth(binhToken, null), Map.class);
		assertThat(link.getStatusCode()).isEqualTo(HttpStatus.OK);
		URI signed = URI.create((String) link.getBody().get("url"));
		var bytes = rest.getForEntity(signed.getRawPath() + "?" + signed.getRawQuery(), byte[].class);
		assertThat(bytes.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(bytes.getBody()).isEqualTo(PNG);

		// Người ngoài hội thoại không lấy được link, không gửi được tệp vào hội thoại.
		assertThat(rest.exchange("/api/chat/messages/" + imageMessage + "/attachment", HttpMethod.GET, auth(cuongToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(upload(cuongToken, conversation, "x.pdf", "%PDF".getBytes(), null).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

		// Loại tệp bị chặn, ảnh giả, quá 10 MB, chưa đăng nhập.
		assertThat(upload(anToken, conversation, "trang.html", "<script>".getBytes(), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(upload(anToken, conversation, "fake.png", "not an image".getBytes(), null).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(upload(anToken, conversation, "lon.pdf", new byte[10 * 1024 * 1024 + 1], null).getStatusCode().value())
				.isEqualTo(413);
		assertThat(upload(null, conversation, "a.pdf", "%PDF".getBytes(), null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE conversation_id = ?", Integer.class, conversation)).isEqualTo(2);

		// Thu hồi: ẩn thông tin tệp và không cấp link nữa.
		var recalled = rest.postForEntity("/api/chat/messages/" + imageMessage + "/recall", auth(anToken, null), Map.class);
		assertThat(recalled.getBody().get("attachment")).isNull();
		assertThat(rest.exchange("/api/chat/messages/" + imageMessage + "/attachment", HttpMethod.GET, auth(binhToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@SuppressWarnings("rawtypes")
	private ResponseEntity<Map> upload(String token, UUID conversation, String fileName, byte[] data, String caption) {
		var body = new LinkedMultiValueMap<String, Object>();
		body.add("file", new ByteArrayResource(data) {
			@Override
			public String getFilename() {
				return fileName;
			}
		});
		if (caption != null) {
			body.add("caption", caption);
		}
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.MULTIPART_FORM_DATA);
		if (token != null) {
			headers.setBearerAuth(token);
		}
		return rest.postForEntity("/api/chat/conversations/" + conversation + "/attachments", new HttpEntity<>(body, headers), Map.class);
	}

	@Test
	void websocketDeliversMessageToBothSidesAndRejectsMissingToken() throws Exception {
		BlockingQueue<Map<String, Object>> binhInbox = new LinkedBlockingQueue<>();
		BlockingQueue<Map<String, Object>> anInbox = new LinkedBlockingQueue<>();
		StompSession binhSession = connect(binhToken);
		StompSession anSession = connect(anToken);
		binhSession.subscribe("/user/queue/chat.messages", collector(binhInbox));
		anSession.subscribe("/user/queue/chat.messages", collector(anInbox));
		// SUBSCRIBE là bất đồng bộ; chờ broker đăng ký xong trước khi gửi để không mất tin.
		Thread.sleep(500);

		anSession.send("/app/chat.send", Map.of("recipientId", binh.toString(), "content", "Qua WebSocket", "clientMsgId", "ws-1"));

		Map<String, Object> received = binhInbox.poll(10, TimeUnit.SECONDS);
		assertThat(received).as("Bình phải nhận được tin realtime").isNotNull();
		assertThat(received).containsEntry("content", "Qua WebSocket").containsEntry("senderId", an.toString());
		Map<String, Object> echoed = anInbox.poll(10, TimeUnit.SECONDS);
		assertThat(echoed).as("Người gửi nhận lại tin để khớp clientMsgId").isNotNull().containsEntry("clientMsgId", "ws-1");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM chat_messages WHERE id = ?", Integer.class,
				UUID.fromString((String) received.get("id")))).isEqualTo(1);

		// Lỗi nghiệp vụ qua WebSocket trả về hàng đợi lỗi riêng thay vì làm rớt kết nối.
		BlockingQueue<Map<String, Object>> anErrors = new LinkedBlockingQueue<>();
		anSession.subscribe("/user/queue/chat.errors", collector(anErrors));
		Thread.sleep(500);
		anSession.send("/app/chat.send", Map.of("recipientId", binh.toString(), "content", " "));
		assertThat(anErrors.poll(10, TimeUnit.SECONDS)).isNotNull().containsEntry("code", "BAD_REQUEST");

		assertThatThrownBy(() -> connect(null)).as("CONNECT thiếu token phải bị từ chối").isInstanceOf(Exception.class);
	}

	private StompSession connect(String token) throws Exception {
		StompHeaders connectHeaders = new StompHeaders();
		if (token != null) {
			connectHeaders.add("Authorization", "Bearer " + token);
		}
		return stompClient.connectAsync("ws://localhost:" + port + "/ws", new WebSocketHttpHeaders(), connectHeaders,
				new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
	}

	private static StompFrameHandler collector(BlockingQueue<Map<String, Object>> queue) {
		return new StompFrameHandler() {
			@Override
			public Type getPayloadType(StompHeaders headers) {
				return Map.class;
			}

			@Override
			@SuppressWarnings("unchecked")
			public void handleFrame(StompHeaders headers, Object payload) {
				queue.add((Map<String, Object>) payload);
			}
		};
	}

	private UUID newTenant() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty chat')", id, "CHAT-" + id);
		return id;
	}

	private UUID newUser(UUID tenantId, String fullName, UUID role) {
		UUID employee = UUID.randomUUID();
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				employee, tenantId, "E-" + employee, fullName, LocalDate.of(2020, 1, 1));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phoneOf(user), passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, role, tenantId, LocalDate.now().minusDays(1));
		return user;
	}

	private String login(UUID user) {
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phoneOf(user), "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private static String phoneOf(UUID user) {
		return "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
	}

	private static String messagesUrl(UUID conversation) {
		return "/api/chat/conversations/" + conversation + "/messages";
	}

	private static <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(jwt);
		return new HttpEntity<>(body, headers);
	}
}
