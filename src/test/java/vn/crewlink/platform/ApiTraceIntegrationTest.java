package vn.crewlink.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import vn.crewlink.support.AbstractIntegrationTest;

/** Truy vết request API: trace ID, lưu api_request_logs và REST tra cứu. */
class ApiTraceIntegrationTest extends AbstractIntegrationTest {

	private static final UUID ADMIN_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000001");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final String TRACES = "/api/platform/traces";

	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;

	private UUID tenantId;
	private UUID adminId;
	private String adminToken;
	private String employeeToken;

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "TRC-" + tenantId, "Công ty");
		// Test không chạy `crew upgrade` nên tự seed permission như PlatformPermissionPatch khai báo.
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, 'Xem trace', 'platform') "
				+ "ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), PlatformPermissions.API_TRACE_READ);
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class,
				PlatformPermissions.API_TRACE_READ);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
				ADMIN_ROLE, permission);
		adminId = UUID.randomUUID();
		adminToken = login(adminId, ADMIN_ROLE);
		employeeToken = login(UUID.randomUUID(), EMPLOYEE_ROLE);
	}

	private String login(UUID userId, UUID roleId) {
		String phone = "09" + String.format("%08d", Math.abs(userId.getLeastSignificantBits() % 100000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), userId, roleId, tenantId,
				LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private HttpEntity<Void> request(String token, String traceId) {
		HttpHeaders headers = new HttpHeaders();
		if (token != null) headers.setBearerAuth(token);
		if (traceId != null) headers.set(RequestTracing.HEADER, traceId);
		return new HttpEntity<>(headers);
	}

	private Map<String, Object> awaitLog(String traceId) {
		return Awaitility.await().atMost(Duration.ofSeconds(10)).until(() -> {
			List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM api_request_logs WHERE trace_id = ?", traceId);
			return rows.isEmpty() ? null : rows.getFirst();
		}, row -> row != null);
	}

	@Test
	void echoesValidClientTraceIdAndPersistsRequestWithUser() {
		String traceId = "client-" + UUID.randomUUID();
		var response = rest.exchange(TRACES + "?path=/api/none&size=5", HttpMethod.GET, request(adminToken, traceId), Map.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getHeaders().getFirst(RequestTracing.HEADER)).isEqualTo(traceId);
		Map<String, Object> row = awaitLog(traceId);
		assertThat(row.get("http_method")).isEqualTo("GET");
		// Query string không được lưu (có thể chứa dữ liệu nhạy cảm).
		assertThat(row.get("path")).isEqualTo(TRACES);
		assertThat(row.get("status")).isEqualTo(200);
		assertThat(row.get("user_id")).isEqualTo(adminId);
		assertThat(((Number) row.get("duration_ms")).longValue()).isGreaterThanOrEqualTo(0L);
	}

	@Test
	void generatesTraceIdWhenMissingOrUnsafe() {
		var missing = rest.exchange(TRACES, HttpMethod.GET, request(adminToken, null), Map.class);
		String generated = missing.getHeaders().getFirst(RequestTracing.HEADER);
		assertThat(generated).matches("[0-9a-f]{32}");

		// Ký tự không an toàn (khoảng trắng, quá ngắn) bị thay bằng ID do server sinh — chống log injection.
		var unsafe = rest.exchange(TRACES, HttpMethod.GET, request(adminToken, "bad id with spaces"), Map.class);
		assertThat(unsafe.getHeaders().getFirst(RequestTracing.HEADER)).matches("[0-9a-f]{32}");
		var tooShort = rest.exchange(TRACES, HttpMethod.GET, request(adminToken, "abc"), Map.class);
		assertThat(tooShort.getHeaders().getFirst(RequestTracing.HEADER)).matches("[0-9a-f]{32}");
	}

	@Test
	void unauthenticatedRequestIsTracedWithoutUser() {
		String traceId = "anon-" + UUID.randomUUID();
		var response = rest.exchange(TRACES, HttpMethod.GET, request(null, traceId), Map.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getHeaders().getFirst(RequestTracing.HEADER)).isEqualTo(traceId);
		Map<String, Object> row = awaitLog(traceId);
		assertThat(row.get("status")).isEqualTo(401);
		assertThat(row.get("user_id")).isNull();
	}

	@Test
	void nonApiPathsAreNotTraced() {
		var response = rest.getForEntity("/actuator/health", Map.class);
		assertThat(response.getHeaders().getFirst(RequestTracing.HEADER)).isNull();
	}

	@Test
	void searchFiltersByTraceIdAndRequiresPermission() {
		String traceId = "search-" + UUID.randomUUID();
		rest.exchange(TRACES + "?size=1", HttpMethod.GET, request(employeeToken, traceId), Map.class);
		awaitLog(traceId);

		ResponseEntity<Map> result = rest.exchange(TRACES + "?traceId=" + traceId + "&method=get&minStatus=400",
				HttpMethod.GET, request(adminToken, null), Map.class);
		assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(result.getBody()).containsKeys("items", "total", "page", "size");
		assertThat(((Number) result.getBody().get("total")).longValue()).isEqualTo(1L);
		List<Map<String, Object>> items = (List<Map<String, Object>>) result.getBody().get("items");
		assertThat(items.getFirst().get("traceId")).isEqualTo(traceId);
		assertThat(items.getFirst().get("status")).isEqualTo(403);

		ResponseEntity<Map> none = rest.exchange(TRACES + "?traceId=" + traceId + "&maxStatus=299&from="
				+ Instant.now().minus(Duration.ofHours(1)), HttpMethod.GET, request(adminToken, null), Map.class);
		assertThat(((Number) none.getBody().get("total")).longValue()).isZero();

		assertThat(rest.exchange(TRACES, HttpMethod.GET, request(employeeToken, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(TRACES, HttpMethod.GET, request(null, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void invalidSearchReturnsBadRequestWithTraceIdInProblemDetail() {
		String traceId = "bad-" + UUID.randomUUID();
		var badSize = rest.exchange(TRACES + "?size=500", HttpMethod.GET, request(adminToken, traceId), Map.class);
		assertThat(badSize.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(badSize.getBody().get(RequestTracing.PROBLEM_PROPERTY)).isEqualTo(traceId);

		assertThat(rest.exchange(TRACES + "?method=FOO", HttpMethod.GET, request(adminToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(TRACES + "?minStatus=500&maxStatus=400", HttpMethod.GET, request(adminToken, null),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(TRACES + "?userId=not-a-uuid", HttpMethod.GET, request(adminToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void retentionJobPurgesExpiredLogs(@Autowired org.springframework.context.ApplicationContext context) {
		String oldTrace = "old-" + UUID.randomUUID();
		jdbc.update("INSERT INTO api_request_logs (id, trace_id, http_method, path, status, duration_ms, occurred_at, "
				+ "created_at, updated_at) VALUES (?, ?, 'GET', '/api/x', 200, 1, now() - interval '400 days', now(), now())",
				UUID.randomUUID(), oldTrace);
		Object job = context.getBean("apiTraceRetentionJob");
		int deleted = (int) org.springframework.test.util.ReflectionTestUtils.invokeMethod(job, "purgeExpired");
		assertThat(deleted).isGreaterThanOrEqualTo(1);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM api_request_logs WHERE trace_id = ?", Integer.class, oldTrace))
				.isZero();
	}
}
