package vn.crewlink.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;
import vn.crewlink.support.AbstractIntegrationTest;

/** Smoke: template producer render + ghi history IN_APP (Firebase tắt soft-skip MAIL). */
class ProducerNotifySmokeTest extends AbstractIntegrationTest {

	@Autowired
	private NotificationService notifications;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private PasswordEncoder passwords;

	private UUID tenantId;
	private UUID userId;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		UUID employeeId = UUID.randomUUID();
		userId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "P-" + tenantId.toString().substring(0, 8), "Producer");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, email, hired_at) VALUES (?, ?, ?, ?, ?, ?)",
				employeeId, tenantId, "E1", "Nguyen A", "a@crew.link", LocalDate.now());
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				userId, "09" + Math.abs(userId.getLeastSignificantBits() % 100_000_000L),
				passwords.encode("Pass@123"), employeeId);
	}

	@Test
	void explanationDecisionTemplateProducesInAppHistory() {
		UUID messageId = notifications.notify(new NotificationCommand(
				tenantId, userId, "EXPLANATION_DECISION",
				Map.of("outcome", "APPROVED", "workDate", LocalDate.now().toString()),
				Map.of("path", "/attendance"), null,
				"test:explanation:" + UUID.randomUUID(), null));
		assertThat(messageId).isNotNull();
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			Integer count = jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, userId, "EXPLANATION_DECISION");
			assertThat(count).isEqualTo(1);
		});
	}

	@Test
	void delegationGrantedTemplateProducesInAppHistory() {
		UUID messageId = notifications.notify(new NotificationCommand(
				tenantId, userId, "DELEGATION_GRANTED",
				Map.of("fromDate", LocalDate.now().toString(), "toDate", LocalDate.now().plusDays(7).toString()),
				Map.of("path", "/workflow"), null,
				"test:delegation:" + UUID.randomUUID(), null));
		assertThat(messageId).isNotNull();
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			Integer count = jdbc.queryForObject(
					"SELECT count(*) FROM notification_history WHERE recipient_user_id = ? AND template_code = ?",
					Integer.class, userId, "DELEGATION_GRANTED");
			assertThat(count).isEqualTo(1);
		});
	}
}
