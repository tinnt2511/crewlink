package vn.crewlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.attendance.TimesheetReviewChanged;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.payroll.PayrollRunLocked;
import vn.crewlink.support.AbstractIntegrationTest;

@Import(NotificationIntegrationTest.FakePush.class)
class NotificationIntegrationTest extends AbstractIntegrationTest {
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final List<String> ZNS_REQUESTS = new CopyOnWriteArrayList<>();
	private static final List<String> PUSHES = new CopyOnWriteArrayList<>();
	private static final HttpServer ZNS;
	static {
		try {
			ZNS = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			ZNS.createContext("/message/template", exchange -> {
				ZNS_REQUESTS.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
				byte[] out = "{\"error\":0}".getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(200, out.length); exchange.getResponseBody().write(out); exchange.close();
			});
			ZNS.start();
		} catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
	}
	@TestConfiguration static class FakePush {
		@Bean PushGateway pushGateway() { return (platform, token, title, body, link) -> PUSHES.add(platform + ":" + token + ":" + title); }
	}
	@DynamicPropertySource static void zns(DynamicPropertyRegistry registry) {
		registry.add("crewlink.notification.zns.endpoint", () -> "http://127.0.0.1:" + ZNS.getAddress().getPort() + "/message/template");
		registry.add("crewlink.notification.zns.access-token", () -> "token");
		registry.add("crewlink.notification.zns.template-id", () -> "tpl");
	}
	@AfterAll static void stop() { ZNS.stop(0); }

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate tx;
	@Autowired ApplicationContext context;
	private UUID tenant, employee, manager, member, parentUnit, unit, user;
	private String token, phone, managerToken;

	@BeforeEach void seed() {
		ZNS_REQUESTS.clear(); PUSHES.clear();
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); manager = UUID.randomUUID(); member = UUID.randomUUID();
		parentUnit = UUID.randomUUID(); unit = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "NTF-" + tenant, "Công ty");
		for (UUID e : List.of(employee, manager, member))
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
					e, tenant, "E" + e.toString().substring(0, 6), "NV " + e.toString().substring(0, 4), LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'NOTIFICATION_READ', 'n', 'notification') ON CONFLICT (code) DO NOTHING", UUID.randomUUID());
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = 'NOTIFICATION_READ' ON CONFLICT DO NOTHING", EMPLOYEE_ROLE);
		user = UUID.randomUUID();
		phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		token = login(user, phone, employee);
		managerToken = login(UUID.randomUUID(), "09" + (10000000L + Math.abs(manager.getLeastSignificantBits() % 90000000L)), manager);
		login(UUID.randomUUID(), "09" + (10000000L + Math.abs(member.getLeastSignificantBits() % 90000000L)), member);
	}
	private String login(UUID id, String phone, UUID employeeId) {
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, EMPLOYEE_ROLE, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> as(String jwt, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }
	private List<Map<String, Object>> inbox(String jwt) {
		return rest.exchange("/api/notifications/me", HttpMethod.GET, as(jwt, null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
	}
	private void publish(Object event) { tx.executeWithoutResult(s -> events.publishEvent(event)); }

	@Test void leaveDecisionReachesInboxIdempotentlyAndForwardsToPushAndZns() {
		assertThat(rest.postForEntity("/api/notifications/me/devices", as(token, Map.of("platform", "ANDROID", "token", "fcm-token-1")), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		LocalDate day = LocalDate.now();
		var event = new LeaveDecided(tenant, employee, "ANNUAL", day, day.plusDays(1), "APPROVED");
		publish(event);
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(inbox(token)).hasSize(1));
		publish(event); // giao lại cùng sự kiện không tạo thông báo trùng
		publish(new LeaveDecided(tenant, employee, "ANNUAL", day.plusDays(5), day.plusDays(5), "REJECTED"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(inbox(token)).hasSize(2));
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE user_id = ?", Integer.class, user)).isEqualTo(2);
		Map<String, Object> first = inbox(token).stream().filter(n -> n.get("type").equals("LEAVE_DECIDED") && n.get("title").equals("Đơn được duyệt")).findFirst().orElseThrow();
		assertThat((String) first.get("body")).contains("nghỉ phép năm");
		assertThat(inbox(managerToken)).isEmpty(); // thông báo của người khác không lộ

		// Hai kênh ngoài có bản giao; gửi nền thành công.
		assertThat(jdbc.queryForList("SELECT channel FROM notification_deliveries d JOIN notifications n ON n.id = d.notification_id WHERE n.user_id = ? ORDER BY channel", String.class, user))
				.containsOnly("PUSH", "ZNS");
		Object service = context.getBean("notificationService");
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			ReflectionTestUtils.invokeMethod(service, "dispatchDue");
			assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_deliveries d JOIN notifications n ON n.id = d.notification_id WHERE n.user_id = ? AND d.status = 'SENT'", Integer.class, user)).isEqualTo(4);
		});
		assertThat(PUSHES).anyMatch(p -> p.startsWith("ANDROID:fcm-token-1:"));
		assertThat(ZNS_REQUESTS).anyMatch(r -> r.contains("\"phone\":\"84" + phone.substring(1) + "\""));

		// Đọc thông báo và tùy chọn kênh: tắt ZNS thì thông báo sau không có bản giao ZNS.
		assertThat(rest.exchange("/api/notifications/me/unread-count", HttpMethod.GET, as(token, null), Map.class).getBody().get("count")).isEqualTo(2);
		assertThat(rest.postForEntity("/api/notifications/me/" + first.get("id") + "/read", as(token, null), Map.class).getBody()).containsEntry("read", true);
		assertThat(rest.exchange("/api/notifications/me/unread-count", HttpMethod.GET, as(token, null), Map.class).getBody().get("count")).isEqualTo(1);
		assertThat(rest.postForEntity("/api/notifications/me/" + first.get("id") + "/read", as(managerToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		var prefs = rest.exchange("/api/notifications/me/preferences", HttpMethod.PUT, as(token, Map.of("email", true, "zns", false, "push", true)), Map.class);
		assertThat(prefs.getBody()).containsEntry("zns", false);
		publish(new LeaveDecided(tenant, employee, "OVERTIME", day, day, "APPROVED"));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(inbox(token)).hasSize(3));
		assertThat(jdbc.queryForList("SELECT d.channel FROM notification_deliveries d JOIN notifications n ON n.id = d.notification_id WHERE n.user_id = ? AND d.status = 'PENDING'", String.class, user)).containsExactly("PUSH");
		assertThat(rest.postForEntity("/api/notifications/me/read-all", as(token, null), Map.class).getBody().get("count")).isEqualTo(0);
		assertThat(rest.exchange("/api/notifications/me", HttpMethod.GET, HttpEntity.EMPTY, Object.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test void timesheetReviewAndPayrollEventsNotifyTheRightPeople() {
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'P')", parentUnit, tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'T')", unit, tenant);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, NULL, 'Phòng', ?, ?)", UUID.randomUUID(), parentUnit, manager, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, ?, 'Tổ 1', ?, ?)", UUID.randomUUID(), unit, parentUnit, employee, LocalDate.of(2024, 1, 1));
		UUID level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), member, unit, position, LocalDate.of(2024, 1, 1));
		Instant until = Instant.now().plusSeconds(86400);
		publish(new TimesheetReviewChanged(tenant, unit, 2026, 9, "TEAM_CONFIRMED", until, Instant.now()));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(inbox(managerToken)).hasSize(1));
		assertThat(inbox(managerToken).getFirst()).containsEntry("type", "TIMESHEET_MANAGER_TODO");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE tenant_id = ? AND type = 'TIMESHEET_REVIEW_OPEN'", Integer.class, tenant)).isEqualTo(1); // thành viên đơn vị
		assertThat(jdbc.queryForObject("SELECT body FROM notifications WHERE tenant_id = ? AND type = 'TIMESHEET_REVIEW_OPEN'", String.class, tenant)).contains("khiếu nại đến");
		publish(new TimesheetReviewChanged(tenant, unit, 2026, 9, "RETURNED", null, Instant.now()));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(inbox(token)).extracting(n -> n.get("type")).contains("TIMESHEET_RETURNED")); // tổ trưởng

		publish(new PayrollRunLocked(tenant, UUID.randomUUID(), 2026, 9, Set.of(member, employee)));
		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE tenant_id = ? AND type = 'PAYSLIP_READY'", Integer.class, tenant)).isEqualTo(2));
		assertThat(jdbc.queryForObject("SELECT string_agg(body, ' ') FROM notifications WHERE type = 'PAYSLIP_READY' AND tenant_id = ?", String.class, tenant)).doesNotContainPattern("\\d{6,}"); // không có số tiền
	}
}
