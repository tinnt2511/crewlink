package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.ScheduledMethodRunnable;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/** Danh mục job định kỳ và lịch sử chạy: chạy thật một job qua bộ lập lịch rồi đọc lại bằng API. */
@SuppressWarnings("unchecked")
class JobHistoryIntegrationTest extends AbstractIntegrationTest {
	private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0001-000000000001");
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final String JOB = "ApiTraceRetentionJob.purgeExpired";
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ObjectProvider<ScheduledTaskHolder> holders;
	private UUID tenant;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "JOBS-" + tenant);
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'JOB_READ', 'JOB_READ', 'platform') ON CONFLICT (code) DO NOTHING", UUID.randomUUID());
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'JOB_READ'", UUID.class);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", ADMIN, permission);
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id = ?", HR, permission);
	}

	private String login(UUID role) {
		UUID employee = UUID.randomUUID(), user = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", employee, tenant, "J" + employee.toString().substring(0, 6), LocalDate.of(2020, 1, 1));
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}

	private <T> org.springframework.http.ResponseEntity<T> get(String token, String path, Class<T> type) {
		HttpHeaders headers = new HttpHeaders(); if (token != null) headers.setBearerAuth(token);
		return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), type);
	}

	@Test void listsRegisteredJobsAndRecordsARealRun() {
		String admin = login(ADMIN);
		var listed = get(admin, "/api/platform/jobs", Map.class);
		assertThat(listed.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Map<String, Object>> jobs = (List<Map<String, Object>>) listed.getBody().get("jobs");
		assertThat((Integer) listed.getBody().get("registered")).isEqualTo(jobs.size()).isGreaterThanOrEqualTo(9);
		assertThat(jobs).extracting(j -> j.get("key")).contains("FraudDetectionService.nightly", "GraphReconciliationService.nightly", JOB);
		Map<String, Object> cron = jobs.stream().filter(j -> j.get("key").equals("FraudDetectionService.nightly")).findFirst().orElseThrow();
		assertThat(cron).containsEntry("type", "CRON").containsEntry("schedule", "0 0 3 * * *");
		assertThat(cron.get("nextRunAt")).isNotNull();
		Map<String, Object> frequent = jobs.stream().filter(j -> "FIXED_DELAY".equals(j.get("type"))).findFirst().orElseThrow();
		assertThat(frequent.get("recordsEveryRun")).isEqualTo(false);

		// Chạy thật qua bộ lập lịch (có gắn observation) rồi đọc lịch sử.
		holders.orderedStream().flatMap(h -> h.getScheduledTasks().stream())
				.map(t -> t.getTask().getRunnable()).filter(r -> r instanceof ScheduledMethodRunnable m && m.getMethod().getName().equals("purgeExpired"))
				.findFirst().orElseThrow().run();
		var history = get(admin, "/api/platform/jobs/runs?jobKey=" + JOB + "&status=SUCCESS", Map.class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Map<String, Object>> items = (List<Map<String, Object>>) history.getBody().get("items");
		assertThat(items).isNotEmpty();
		assertThat(items.getFirst()).containsEntry("jobKey", JOB).containsEntry("status", "SUCCESS");
		assertThat(items.getFirst().get("durationMs")).isNotNull();
		assertThat(items.getFirst().get("finishedAt")).isNotNull();

		var after = (List<Map<String, Object>>) get(admin, "/api/platform/jobs", Map.class).getBody().get("jobs");
		Map<String, Object> job = after.stream().filter(j -> j.get("key").equals(JOB)).findFirst().orElseThrow();
		assertThat((Map<String, Object>) job.get("lastRun")).containsEntry("status", "SUCCESS");
		assertThat((Integer) job.get("runs24h")).isGreaterThanOrEqualTo(1);
	}

	@Test void validatesFiltersAndEnforcesPermission() {
		assertThat(get(null, "/api/platform/jobs", Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		String hr = login(HR);
		assertThat(get(hr, "/api/platform/jobs", Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(get(hr, "/api/platform/jobs/runs", Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		String admin = login(ADMIN);
		assertThat(get(admin, "/api/platform/jobs/runs?status=BOGUS", Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(get(admin, "/api/platform/jobs/runs?size=0", Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(get(admin, "/api/platform/jobs/runs?size=1000", Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}
}
