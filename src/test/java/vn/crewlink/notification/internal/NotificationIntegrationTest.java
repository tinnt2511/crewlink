package vn.crewlink.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.resttestclient.TestRestTemplate;

import vn.crewlink.notification.internal.FirebaseGateway.PushDelivery;
import vn.crewlink.platform.NotificationChannel;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.support.AbstractIntegrationTest;

class NotificationIntegrationTest extends AbstractIntegrationTest {

	@MockitoBean
	private FirebaseGateway firebase;

	@Autowired
	private NotificationService notifications;

	@Autowired
	private NotificationDispatcher dispatcher;

	@Autowired
	private NotificationRetryJob retryJob;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private TestRestTemplate rest;

	private UUID tenantId;
	private static java.util.List<UUID> seededTemplateIds;
	private UUID userId;
	private String token;

	@DynamicPropertySource
	static void slowRetry(DynamicPropertyRegistry registry) {
		registry.add("crewlink.notification.retry-delay-ms", () -> "3600000");
	}

	@BeforeEach
	void seed() {
		reset(firebase);
		jdbc.update("DELETE FROM notification_history");
		jdbc.update("DELETE FROM notification_message");
		jdbc.update("DELETE FROM notification_preference");
		// Chỉ xóa template do test tự thêm: template seed bằng migration (TASK_ASSIGNED, LEAVE_DECISION...)
		// là dữ liệu tham chiếu mà các test module khác trong cùng database dùng chung.
		if (seededTemplateIds == null) seededTemplateIds = new java.util.ArrayList<>(jdbc.queryForList("SELECT id FROM notification_template", UUID.class));
		jdbc.update(con -> {
			var ps = con.prepareStatement("DELETE FROM notification_template WHERE NOT (id = ANY (?))");
			ps.setArray(1, con.createArrayOf("uuid", seededTemplateIds.toArray()));
			return ps;
		});
		tenantId = UUID.randomUUID();
		UUID employeeId = UUID.randomUUID();
		userId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "N-" + tenantId.toString().substring(0, 8), "Notify");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, email, hired_at) VALUES (?, ?, ?, ?, ?, ?)",
				employeeId, tenantId, "E-" + employeeId.toString().substring(0, 8), "Nguyen Van A", "a@crew.link", LocalDate.now());
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode("Test@" + userId), employeeId);
		ResponseEntity<Map> login = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Test@" + userId), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		token = (String) login.getBody().get("accessToken");
	}

	@Test
	void schemaHasFourTablesWithoutExtras() {
		Integer tables = jdbc.queryForObject("""
				SELECT count(*) FROM information_schema.tables
				WHERE table_name IN ('notification_preference','notification_template','notification_message','notification_history')
				""", Integer.class);
		assertThat(tables).isEqualTo(4);
		Integer extras = jdbc.queryForObject("""
				SELECT count(*) FROM information_schema.columns
				WHERE table_name = 'notification_message' AND column_name IN ('extras', 'firebase_ref')
				""", Integer.class);
		assertThat(extras).isZero();
	}

	@Test
	void copiesLegacyFlagsOnlyForUsersWithAnEmployee() throws Exception {
		UUID withEmployee = insertUser(true);
		UUID withoutEmployee = insertUser(false);
		UUID untouched = insertUser(true);
		jdbc.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'notification.email.enabled', 'false', 'BOOLEAN')",
				UUID.randomUUID(), withEmployee);
		jdbc.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'notification.push.enabled', 'false', 'BOOLEAN')",
				UUID.randomUUID(), withoutEmployee);
		jdbc.update("INSERT INTO setting_definitions (code, module_name, value_type, scope, default_value, description) VALUES ('notification.email.enabled', 'platform', 'BOOLEAN', 'USER', 'true', 'mail') ON CONFLICT (code) DO NOTHING");
		runCopySql();

		Integer copied = jdbc.queryForObject("SELECT count(*) FROM notification_preference WHERE subject_id = ?", Integer.class, withEmployee);
		assertThat(copied).isEqualTo(1);
		Boolean mail = jdbc.queryForObject("SELECT mail_enabled FROM notification_preference WHERE subject_id = ?", Boolean.class, withEmployee);
		Boolean push = jdbc.queryForObject("SELECT push_enabled FROM notification_preference WHERE subject_id = ?", Boolean.class, withEmployee);
		Boolean inApp = jdbc.queryForObject("SELECT in_app_enabled FROM notification_preference WHERE subject_id = ?", Boolean.class, withEmployee);
		assertThat(mail).isFalse();
		assertThat(push).isTrue();
		assertThat(inApp).isTrue();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_preference WHERE subject_id = ?", Integer.class, withoutEmployee)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_preference WHERE subject_id = ?", Integer.class, untouched)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM user_settings WHERE setting_key IN ('notification.email.enabled','notification.push.enabled')", Integer.class)).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM setting_definitions WHERE code IN ('notification.email.enabled','notification.push.enabled')", Integer.class)).isZero();
	}

	@Test
	void skipsWhenNoChannelRemains() {
		insertTemplate("MAIL_ONLY", "MAIL", "vi", true, "[]");
		jdbc.update("""
				INSERT INTO notification_preference (id, tenant_id, subject_type, subject_id, in_app_enabled, mail_enabled, push_enabled, created_at, updated_at)
				VALUES (?, ?, 'USER', ?, true, false, true, now(), now())
				""", UUID.randomUUID(), tenantId, userId);
		UUID id = notifications.notify(command("MAIL_ONLY", null, null, null));
		assertThat(status(id)).isEqualTo("SKIPPED");
		assertThat(historyCount()).isZero();
		verify(firebase, never()).createMail(any(), any(), any(), any(), any());
	}

	@Test
	void rejectsMissingTemplateInactiveTemplateAndMissingParam() {
		assertThatThrownBy(() -> notifications.notify(command("MISSING", null, null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		insertTemplate("OFF", "MAIL", "vi", false, "[]");
		assertThatThrownBy(() -> notifications.notify(command("OFF", null, null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		insertTemplate("NEED_NAME", "MAIL", "vi", true, "[\"name\"]");
		assertThatThrownBy(() -> notifications.notify(command("NEED_NAME", Map.of(), null, null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(countForTenant("notification_message")).isZero();
	}

	@Test
	void rejectsWhenNeitherRequestedLocaleNorVietnameseExists() {
		insertTemplate("ONLY_EN", "MAIL", "en", true, "[]");
		jdbc.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'user.locale', 'fr', 'STRING')",
				UUID.randomUUID(), userId);
		assertThatThrownBy(() -> notifications.notify(command("ONLY_EN", null, null, null)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void fallsBackToVietnameseTemplate() {
		insertTemplate("HELLO", "IN_APP", "vi", true, "[\"name\"]");
		jdbc.update("INSERT INTO user_settings (id, user_id, setting_key, setting_value, value_type) VALUES (?, ?, 'user.locale', 'en', 'STRING')",
				UUID.randomUUID(), userId);
		UUID id = notifications.notify(command("HELLO", Map.of("name", "An"), null, null));
		awaitHistory(id);
		assertThat(jdbc.queryForObject("SELECT title FROM notification_history WHERE message_id = ?", String.class, id)).isEqualTo("Xin chao An");
	}

	@Test
	void rejectsPathThatIsNotRelative() {
		insertTemplate("PING", "IN_APP", "vi", true, "[]");
		assertThatThrownBy(() -> notifications.notify(command("PING", null, Map.of("path", "https://evil"), null)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(countForTenant("notification_message")).isZero();
	}

	@Test
	void acceptsNullDataAndReplacesTemplateChannels() {
		insertTemplate("ALL", "IN_APP,MAIL,PUSH", "vi", true, "[]");
		UUID id = notifications.notify(command("ALL", null, null, java.util.Set.of(NotificationChannel.MAIL)));
		awaitHistory(id);
		String raw = jdbc.queryForObject("SELECT channels_result::text FROM notification_history WHERE message_id = ?", String.class, id);
		assertThat(raw).contains("MAIL").doesNotContain("IN_APP").doesNotContain("PUSH");
		verify(firebase, never()).sendPush(any(), any(), any(), any());
	}

	@Test
	void returnsExistingIdWhenKeyAlreadyOnHistoryOrMessage() {
		insertTemplate("ONCE", "MAIL", "vi", true, "[]");
		UUID first = notifications.notify(command("ONCE", null, null, null, "same-key"));
		awaitHistory(first);
		UUID second = notifications.notify(command("ONCE", null, null, null, "same-key"));
		assertThat(second).isEqualTo(first);
		verify(firebase, timeout(1000).times(1)).createMail(eq(first), any(), any(), any(), any());

		doThrow(new IllegalStateException("mail")).when(firebase).createMail(any(), any(), any(), any(), any());
		UUID failed = notifications.notify(command("ONCE", null, null, null, "fail-key"));
		awaitStatus(failed, "FAILED");
		assertThat(notifications.notify(command("ONCE", null, null, null, "fail-key"))).isEqualTo(failed);
	}

	@Test
	void keepsAllChannelsWhenPreferenceRowIsMissing() {
		insertTemplate("ALL", "IN_APP,MAIL,PUSH", "vi", true, "[]");
		when(firebase.sendPush(any(), any(), any(), any())).thenReturn(PushDelivery.skippedNoToken());
		UUID id = notifications.notify(command("ALL", null, null, null));
		awaitHistory(id);
		String raw = jdbc.queryForObject("SELECT channels_result::text FROM notification_history WHERE message_id = ?", String.class, id);
		assertThat(raw).contains("IN_APP").contains("MAIL").contains("PUSH").contains("SKIPPED_NO_TOKEN");
	}

	@Test
	void mailSuccessWritesHistoryAndDeletesMessage() {
		insertTemplate("MAIL", "MAIL", "vi", true, "[]");
		UUID id = notifications.notify(command("MAIL", null, null, null));
		awaitHistory(id);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_message WHERE id = ?", Integer.class, id)).isZero();
		verify(firebase).createMail(eq(id), eq("a@crew.link"), any(), any(), any());
	}

	@Test
	void mailFailuresFollowTwoThirtySixtyThenDead() {
		insertTemplate("MAIL", "MAIL", "vi", true, "[]");
		doThrow(new IllegalStateException("mail")).when(firebase).createMail(any(), any(), any(), any(), any());
		UUID id = notifications.notify(command("MAIL", null, null, null));
		awaitStatus(id, "FAILED");
		assertBackoff(id, 1, Duration.ofSeconds(2));
		nudgeAndDispatch(id);
		assertBackoff(id, 2, Duration.ofSeconds(30));
		nudgeAndDispatch(id);
		assertBackoff(id, 3, Duration.ofSeconds(60));
		nudgeAndDispatch(id);
		assertThat(status(id)).isEqualTo("DEAD");
		assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_message WHERE id = ?", Integer.class, id)).isEqualTo(4);
		assertThat(historyCount()).isZero();
		assertThat(jdbc.queryForObject("SELECT scheduled_at FROM notification_message WHERE id = ?", Instant.class, id)).isNull();
	}

	@Test
	void firebaseOffSoftSkipsMailAndStillWritesInAppHistory() {
		insertTemplate("MIX", "IN_APP,MAIL,PUSH", "vi", true, "[]");
		doThrow(new IllegalStateException("Firebase đang tắt")).when(firebase).createMail(any(), any(), any(), any(), any());
		when(firebase.sendPush(any(), any(), any(), any())).thenReturn(PushDelivery.skippedNoToken());
		UUID id = notifications.notify(command("MIX", null, null, null));
		awaitHistory(id);
		String raw = jdbc.queryForObject("SELECT channels_result::text FROM notification_history WHERE message_id = ?", String.class, id);
		assertThat(raw).contains("IN_APP").contains("SKIPPED_DISABLED").contains("SKIPPED_NO_TOKEN");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_message WHERE id = ?", Integer.class, id)).isZero();
	}

	@Test
	void pushFailureDoesNotBlockHistoryWhenMailSucceeded() {
		insertTemplate("BOTH", "IN_APP,MAIL,PUSH", "vi", true, "[]");
		when(firebase.sendPush(any(), any(), any(), any())).thenReturn(PushDelivery.failed("rejected"));
		UUID id = notifications.notify(command("BOTH", null, null, null));
		awaitHistory(id);
		String raw = jdbc.queryForObject("SELECT channels_result::text FROM notification_history WHERE message_id = ?", String.class, id);
		assertThat(raw).contains("FAILED").contains("rejected");
	}

	@Test
	void inAppSignalFailureKeepsHistory() {
		insertTemplate("BELL", "IN_APP", "vi", true, "[]");
		doThrow(new IllegalStateException("signal")).when(firebase).sendInAppSignal(any(), any(), any());
		UUID id = notifications.notify(command("BELL", null, null, null));
		awaitHistory(id);
		verify(firebase, timeout(3000)).sendInAppSignal(eq(userId), any(), any());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_history WHERE message_id = ?", Integer.class, id)).isEqualTo(1);
	}

	@Test
	void onlyOneWorkerClaimsTheMessage() throws Exception {
		insertTemplate("MAIL", "MAIL", "vi", true, "[]");
		doThrow(new IllegalStateException("mail")).when(firebase).createMail(any(), any(), any(), any(), any());
		UUID id = notifications.notify(command("MAIL", null, null, null));
		awaitStatus(id, "FAILED");
		jdbc.update("UPDATE notification_message SET next_attempt_at = now() - interval '1 second' WHERE id = ?", id);
		CountDownLatch start = new CountDownLatch(1);
		Thread first = new Thread(() -> {
			await(start);
			dispatcher.dispatch(id);
		});
		Thread second = new Thread(() -> {
			await(start);
			dispatcher.dispatch(id);
		});
		first.start();
		second.start();
		start.countDown();
		first.join(5000);
		second.join(5000);
		assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_message WHERE id = ?", Integer.class, id)).isEqualTo(2);
	}

	@Test
	void inboxRequiresJwtAndListsOnlyInAppForTheTenant() {
		insertTemplate("BELL", "IN_APP", "vi", true, "[]");
		insertTemplate("MAIL", "MAIL", "vi", true, "[]");
		UUID bell = notifications.notify(command("BELL", null, null, null));
		notifications.notify(command("MAIL", null, null, null));
		awaitHistory(bell);

		assertThat(rest.getForEntity("/api/notifications/me?tenantId=" + tenantId, String.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);

		ResponseEntity<NotificationPage> list = rest.exchange(
				"/api/notifications/me?tenantId=" + tenantId, HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(list.getBody().items()).hasSize(1);
		assertThat(list.getBody().hasMore()).isFalse();

		ResponseEntity<NotificationPage> otherTenant = rest.exchange(
				"/api/notifications/me?tenantId=" + UUID.randomUUID(), HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(otherTenant.getBody().items()).isEmpty();

		assertThat(rest.exchange("/api/notifications/me", HttpMethod.GET, auth(), String.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/notifications/history", HttpMethod.GET, auth(), String.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void inboxPagesByStatusAndRejectsBadSize() {
		insertTemplate("BELL", "IN_APP", "vi", true, "[]");
		for (int i = 0; i < 12; i++) {
			UUID id = notifications.notify(command("BELL", null, null, null, "page-" + i));
			awaitHistory(id);
		}
		List<UUID> historyIds = jdbc.queryForList(
				"SELECT id FROM notification_history WHERE tenant_id = ? ORDER BY processed_at DESC", UUID.class, tenantId);
		assertThat(historyIds).hasSize(12);
		// 5 đã đọc (cũ hơn), 7 chưa đọc
		for (int i = 7; i < 12; i++) {
			jdbc.update("UPDATE notification_history SET read_at = now() WHERE id = ?", historyIds.get(i));
		}

		ResponseEntity<NotificationPage> page0 = rest.exchange(
				"/api/notifications/me?tenantId=" + tenantId + "&status=ALL&page=0&size=10",
				HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(page0.getBody().items()).hasSize(10);
		assertThat(page0.getBody().hasMore()).isTrue();
		assertThat(page0.getBody().page()).isZero();
		assertThat(page0.getBody().size()).isEqualTo(10);

		ResponseEntity<NotificationPage> page1 = rest.exchange(
				"/api/notifications/me?tenantId=" + tenantId + "&status=ALL&page=1&size=10",
				HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(page1.getBody().items()).hasSize(2);
		assertThat(page1.getBody().hasMore()).isFalse();

		ResponseEntity<NotificationPage> unread = rest.exchange(
				"/api/notifications/me?tenantId=" + tenantId + "&status=UNREAD&page=0&size=10",
				HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(unread.getBody().items()).hasSize(7);
		assertThat(unread.getBody().items()).allMatch(v -> v.readAt() == null);

		ResponseEntity<NotificationPage> read = rest.exchange(
				"/api/notifications/me?tenantId=" + tenantId + "&status=READ&page=0&size=10",
				HttpMethod.GET, auth(), NotificationPage.class);
		assertThat(read.getBody().items()).hasSize(5);
		assertThat(read.getBody().items()).allMatch(v -> v.readAt() != null);

		assertThat(rest.exchange("/api/notifications/me?tenantId=" + tenantId + "&size=0",
				HttpMethod.GET, auth(), String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/notifications/me?tenantId=" + tenantId + "&size=51",
				HttpMethod.GET, auth(), String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void inboxIndexesExistAfterMigration() {
		Integer oldGone = jdbc.queryForObject("""
				SELECT count(*) FROM pg_indexes
				WHERE indexname = 'idx_notification_history_inbox'
				""", Integer.class);
		assertThat(oldGone).isZero();
		Integer partials = jdbc.queryForObject("""
				SELECT count(*) FROM pg_indexes
				WHERE indexname IN ('idx_nh_inbox_all', 'idx_nh_inbox_unread', 'idx_nh_inbox_read')
				""", Integer.class);
		assertThat(partials).isEqualTo(3);
	}

	@Test
	void readUnreadAndPreferencesAndTokens() {
		insertTemplate("BELL", "IN_APP", "vi", true, "[]");
		UUID bell = notifications.notify(command("BELL", null, null, null));
		awaitHistory(bell);
		UUID historyId = jdbc.queryForObject("SELECT id FROM notification_history WHERE message_id = ?", UUID.class, bell);

		ResponseEntity<UnreadCount> unread = rest.exchange(
				"/api/notifications/me/unread-count?tenantId=" + tenantId, HttpMethod.GET, auth(), UnreadCount.class);
		assertThat(unread.getBody().count()).isEqualTo(1);

		assertThat(rest.exchange("/api/notifications/me/" + historyId + "/read?tenantId=" + tenantId,
				HttpMethod.POST, auth(), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(jdbc.queryForObject("SELECT read_at FROM notification_history WHERE id = ?", Instant.class, historyId)).isNotNull();

		notifications.notify(command("BELL", null, null, null, "second"));
		await().until(() -> historyCount() == 2);
		assertThat(rest.exchange("/api/notifications/me/read-all?tenantId=" + tenantId, HttpMethod.POST, auth(), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange("/api/notifications/me/unread-count?tenantId=" + tenantId, HttpMethod.GET, auth(), UnreadCount.class).getBody().count())
				.isZero();

		NotificationPreferenceView defaults = rest.exchange(
				"/api/notifications/me/preferences?tenantId=" + tenantId, HttpMethod.GET, auth(), NotificationPreferenceView.class).getBody();
		assertThat(defaults.mailEnabled()).isTrue();

		HttpEntity<PreferenceRequest> put = new HttpEntity<>(new PreferenceRequest(true, false, true, UUID.randomUUID()), headers());
		assertThat(rest.exchange("/api/notifications/me/preferences?tenantId=" + tenantId, HttpMethod.PUT, put, NotificationPreferenceView.class)
				.getBody().mailEnabled()).isFalse();
		UUID skipped = notifications.notify(command("BELL", null, null, java.util.Set.of(NotificationChannel.MAIL), "mail-off"));
		assertThat(status(skipped)).isEqualTo("SKIPPED");

		HttpEntity<PushTokenRequest> tokenBody = new HttpEntity<>(new PushTokenRequest("tok-1", "Chrome", UUID.randomUUID()), headers());
		assertThat(rest.exchange("/api/notifications/me/push-tokens", HttpMethod.POST, tokenBody, Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		verify(firebase).upsertToken(eq(userId), eq("tok-1"), eq("Chrome"));
		assertThat(rest.exchange("/api/notifications/me/push-tokens?token=tok-1", HttpMethod.DELETE, auth(), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		verify(firebase).deleteToken("tok-1");

		// Firebase tắt trong test: web không nhận cấu hình và không bật thông báo đẩy.
		assertThat(rest.exchange("/api/notifications/push-config", HttpMethod.GET, auth(), Map.class).getBody())
				.containsEntry("enabled", false);
	}

	private void await(CountDownLatch latch) {
		try {
			latch.await(5, TimeUnit.SECONDS);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	private org.awaitility.core.ConditionFactory await() {
		return org.awaitility.Awaitility.await().atMost(Duration.ofSeconds(10));
	}

	private void awaitHistory(UUID messageId) {
		await().until(() -> jdbc.queryForObject("SELECT count(*) FROM notification_history WHERE message_id = ?", Integer.class, messageId) == 1);
	}

	private void awaitStatus(UUID id, String expected) {
		await().until(() -> expected.equals(status(id)));
	}

	private String status(UUID id) {
		return jdbc.queryForObject("SELECT status FROM notification_message WHERE id = ?", String.class, id);
	}

	private int historyCount() {
		return countForTenant("notification_history");
	}

	private int countForTenant(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE tenant_id = ?", Integer.class, tenantId);
	}

	private void assertBackoff(UUID id, int attempts, Duration wait) {
		assertThat(jdbc.queryForObject("SELECT attempt_count FROM notification_message WHERE id = ?", Integer.class, id)).isEqualTo(attempts);
		Instant next = jdbc.queryForObject("SELECT next_attempt_at FROM notification_message WHERE id = ?", Instant.class, id);
		assertThat(next).isAfter(Instant.now().plus(wait).minusSeconds(3)).isBefore(Instant.now().plus(wait).plusSeconds(3));
	}

	private void nudgeAndDispatch(UUID id) {
		jdbc.update("UPDATE notification_message SET next_attempt_at = now() - interval '1 second', status = 'FAILED' WHERE id = ?", id);
		retryJob.retryDue();
	}

	private NotificationCommand command(String code, Map<String, String> params, Map<String, String> data, java.util.Set<NotificationChannel> channels) {
		return command(code, params, data, channels, null);
	}

	private NotificationCommand command(String code, Map<String, String> params, Map<String, String> data,
			java.util.Set<NotificationChannel> channels, String key) {
		return new NotificationCommand(tenantId, userId, code, params, data, channels, key, null);
	}

	private void insertTemplate(String code, String channels, String locale, boolean active, String schema) {
		jdbc.update("""
				INSERT INTO notification_template (id, tenant_id, code, channel_default, title_template, body_template, data_schema, locale, active, created_at, updated_at)
				VALUES (?, NULL, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, now(), now())
				""", UUID.randomUUID(), code, channels, "Xin chao ${name}", "Noi dung ${name}", schema, locale, active);
	}

	private UUID insertUser(boolean withEmployee) {
		UUID id = UUID.randomUUID();
		UUID employeeId = null;
		if (withEmployee) {
			employeeId = UUID.randomUUID();
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, ?, ?, ?)",
					employeeId, tenantId, "X-" + employeeId.toString().substring(0, 8), "Copy", LocalDate.now());
		}
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				id, "08" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L)), passwordEncoder.encode("x"), employeeId);
		return id;
	}

	private void runCopySql() throws Exception {
		String sql = new String(new ClassPathResource("vn/crewlink/notification/db/migration/V45__create_notification_schema.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		String copy = sql.substring(sql.indexOf("-- COPY_START") + "-- COPY_START".length(), sql.indexOf("-- COPY_END"));
		for (String statement : copy.split(";")) {
			String trimmed = statement.trim();
			if (!trimmed.isEmpty()) {
				jdbc.execute(trimmed);
			}
		}
	}

	private HttpEntity<Void> auth() {
		return new HttpEntity<>(headers());
	}

	private HttpHeaders headers() {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		return headers;
	}
}
