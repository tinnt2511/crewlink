package vn.crewlink.attendance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.payroll.PayrollRunLocked;
import vn.crewlink.support.AbstractIntegrationTest;

/** Producer thông báo của công/lương gọi platform.NotificationService; kiểm tra người nhận theo cây tổ chức và nội dung an toàn. */
class AttendanceNotificationIntegrationTest extends AbstractIntegrationTest {
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ApplicationEventPublisher events;
	@Autowired TransactionTemplate tx;
	private UUID tenant, head, manager, member, headUser, managerUser, memberUser, parentUnit, unit;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); head = UUID.randomUUID(); manager = UUID.randomUUID(); member = UUID.randomUUID();
		parentUnit = UUID.randomUUID(); unit = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "NTF-" + tenant, "Công ty");
		for (UUID e : List.of(head, manager, member))
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
					e, tenant, "E" + e.toString().substring(0, 6), "NV " + e.toString().substring(0, 4), LocalDate.of(2024, 1, 1));
		headUser = user(head); managerUser = user(manager); memberUser = user(member);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'P')", parentUnit, tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'T')", unit, tenant);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, NULL, 'Phòng', ?, ?)", UUID.randomUUID(), parentUnit, manager, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, ?, 'Tổ 1', ?, ?)", UUID.randomUUID(), unit, parentUnit, head, LocalDate.of(2024, 1, 1));
		UUID level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), member, unit, position, LocalDate.of(2024, 1, 1));
	}
	private UUID user(UUID employee) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id,
				"09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L)), passwords.encode("Pass@123"), employee);
		return id;
	}
	private void publish(Object event) { tx.executeWithoutResult(s -> events.publishEvent(event)); }
	private int count(String template, UUID user) {
		return jdbc.queryForObject("SELECT count(*) FROM notification_history WHERE tenant_id = ? AND template_code = ? AND recipient_user_id = ?", Integer.class, tenant, template, user);
	}

	@Test void reviewDisputeAdjustmentAndPayslipEventsNotifyTheRightPeople() {
		publish(new TimesheetReviewChanged(tenant, unit, 2026, 9, "TEAM_CONFIRMED", Instant.now().plusSeconds(86400), Instant.now()));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			assertThat(count("TIMESHEET_MANAGER_TODO", managerUser)).isEqualTo(1); // quản lý cấp trên
			assertThat(count("TIMESHEET_REVIEW_OPEN", memberUser)).isEqualTo(1);   // thành viên đơn vị
		});
		assertThat(count("TIMESHEET_MANAGER_TODO", headUser)).isZero();
		assertThat(jdbc.queryForObject("SELECT body FROM notification_history WHERE template_code = 'TIMESHEET_REVIEW_OPEN' AND recipient_user_id = ?", String.class, memberUser))
				.contains("Tổ 1").contains("9/2026").contains("khiếu nại đến");

		publish(new TimesheetReviewChanged(tenant, unit, 2026, 9, "RETURNED", null, Instant.now()));
		publish(new TimesheetDisputeChanged(tenant, UUID.randomUUID(), unit, member, LocalDate.of(2026, 9, 10), "SUBMITTED", Instant.now()));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			assertThat(count("TIMESHEET_RETURNED", headUser)).isEqualTo(1);
			assertThat(count("TIMESHEET_DISPUTE_TODO", headUser)).isEqualTo(1);
		});

		UUID dispute = UUID.randomUUID();
		var resolved = new TimesheetDisputeChanged(tenant, dispute, unit, member, LocalDate.of(2026, 9, 10), "ACCEPTED", Instant.now());
		publish(resolved); publish(resolved); // giao lại cùng sự kiện: idempotent theo khóa
		publish(new AttendancePunchAdjusted(tenant, member, LocalDate.of(2026, 9, 10), "VOIDED", Instant.now()));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
			assertThat(count("TIMESHEET_DISPUTE_RESOLVED", memberUser)).isEqualTo(1);
			assertThat(count("TIMESHEET_ADJUSTED", memberUser)).isEqualTo(1);
		});

		publish(new TimesheetReviewChanged(tenant, unit, 2026, 9, "MANAGER_CONFIRMED", null, Instant.now()));
		publish(new PayrollRunLocked(tenant, UUID.randomUUID(), 2026, 9, Set.of(member, head, UUID.randomUUID())));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
			assertThat(jdbc.queryForObject("SELECT count(*) FROM notification_history WHERE tenant_id = ? AND template_code = 'PAYSLIP_READY'", Integer.class, tenant)).isEqualTo(2));
		assertThat(jdbc.queryForObject("SELECT string_agg(body, ' ') FROM notification_history WHERE tenant_id = ? AND template_code = 'PAYSLIP_READY'", String.class, tenant))
				.doesNotContainPattern("\\d{6,}"); // không có số tiền
	}
}
