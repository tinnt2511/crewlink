package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.attendance.PunchDeviceObserved;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Issue #77: chiếu lượt chấm có thiết bị/kiosk sang Neo4j dạng gộp theo ngày, replay idempotent, event đến muộn,
 * thiết bị dùng chung nhiều nhân viên, và đối soát với Postgres (kể cả log bị hủy).
 */
@SuppressWarnings("unchecked")
class DeviceGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0001-000000000001");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired PlatformTransactionManager transactions;
	private UUID tenant;
	private String adminToken;
	private final Instant noon = LocalDate.now(ZONE).atTime(12, 0).atZone(ZONE).toInstant();

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "DEV-" + tenant);
		for (String code : new String[] {"GRAPH_DEVICE_QUERY", "GRAPH_RECONCILE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'graph') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", ADMIN, permission);
		}
		adminToken = login(ADMIN);
	}

	private UUID employee() {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, tenant, "D" + id.toString().substring(0, 8), LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID role) {
		UUID employee = employee(), user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)", UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); if (jwt != null) headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private PunchDeviceObserved event(UUID punch, UUID employee, String device, UUID kiosk, Instant at) {
		return new PunchDeviceObserved(tenant, punch, employee, device, "GPS", null, kiosk, at);
	}

	private void publish(PunchDeviceObserved... events) {
		new TransactionTemplate(transactions).executeWithoutResult(status -> { for (var e : events) publisher.publishEvent(e); });
	}

	private List<org.neo4j.driver.Record> cypher(String query) {
		try (var session = neo4j.session()) { return session.run(query, Map.of("t", tenant.toString())).list(); }
	}

	private long count(String query) { return cypher(query).getFirst().get(0).asLong(); }

	private static final String PUNCHED = "MATCH (:Employee {tenantId: $t})-[r:PUNCHED]->(:Device {tenantId: $t}) RETURN count(r)";
	private static final String AGGREGATES = "MATCH (:Employee {tenantId: $t})-[a:PUNCHED_AT]->(:Device {tenantId: $t}) RETURN count(a)";

	@Test void projectsAggregatedEdgeAndReplayIsIdempotent() {
		UUID a = employee(), punch = UUID.randomUUID();
		publish(event(punch, a, "phone-aaaaaaaa", null, noon));
		await().atMost(Duration.ofSeconds(30)).until(() -> count(PUNCHED) == 1);
		publish(event(punch, a, "phone-aaaaaaaa", null, noon)); // bản tin lặp lại
		publish(event(UUID.randomUUID(), a, "phone-aaaaaaaa", null, noon.plusSeconds(600)));
		await().atMost(Duration.ofSeconds(30)).until(() -> count(PUNCHED) == 2);
		assertThat(count(AGGREGATES)).as("một cạnh gộp cho nhân viên × thiết bị × ngày").isEqualTo(1);
		var edge = cypher("MATCH (:Employee {tenantId: $t})-[a:PUNCHED_AT]->(:Device {tenantId: $t}) RETURN a.count AS c, a.firstAt AS f, a.lastAt AS l").getFirst();
		assertThat(edge.get("c").asLong()).isEqualTo(2);
		assertThat(edge.get("f").asLong()).isEqualTo(noon.toEpochMilli());
		assertThat(edge.get("l").asLong()).isEqualTo(noon.plusSeconds(600).toEpochMilli());
		assertThat(count("MATCH (n:PunchLog {tenantId: $t}) RETURN count(n)")).as("không tạo node cho từng lượt chấm").isZero();
	}

	@Test void lateOlderEventRecomputesTheDay() {
		UUID a = employee();
		publish(event(UUID.randomUUID(), a, "phone-bbbbbbbb", null, noon));
		await().atMost(Duration.ofSeconds(30)).until(() -> count(PUNCHED) == 1);
		publish(event(UUID.randomUUID(), a, "phone-bbbbbbbb", null, noon.minusSeconds(3 * 3600))); // đến muộn nhưng xảy ra sớm hơn
		await().atMost(Duration.ofSeconds(30)).until(() -> count(PUNCHED) == 2);
		var edge = cypher("MATCH (:Employee {tenantId: $t})-[a:PUNCHED_AT]->(:Device {tenantId: $t}) RETURN a.count AS c, a.firstAt AS f, a.lastAt AS l").getFirst();
		assertThat(edge.get("c").asLong()).isEqualTo(2);
		assertThat(edge.get("f").asLong()).isEqualTo(noon.minusSeconds(3 * 3600).toEpochMilli());
		assertThat(edge.get("l").asLong()).isEqualTo(noon.toEpochMilli());
	}

	@Test void answersWhichDevicesPunchedForMoreThanNEmployeesInADay() {
		UUID a = employee(), b = employee(), c = employee(), loner = employee();
		publish(event(UUID.randomUUID(), a, "phone-shared01", null, noon), event(UUID.randomUUID(), b, "phone-shared01", null, noon.plusSeconds(30)),
				event(UUID.randomUUID(), c, "phone-shared01", null, noon.plusSeconds(60)), event(UUID.randomUUID(), c, "phone-shared01", null, noon.plusSeconds(90)),
				event(UUID.randomUUID(), a, "phone-pair0002", null, noon), event(UUID.randomUUID(), b, "phone-pair0002", null, noon),
				event(UUID.randomUUID(), loner, "phone-solo0003", null, noon));
		await().atMost(Duration.ofSeconds(30)).until(() -> count(PUNCHED) == 7);
		String path = "/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE);

		var three = rest.exchange(path + "&minEmployees=3", HttpMethod.GET, auth(adminToken, null), LIST);
		assertThat(three.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(three.getBody()).singleElement().satisfies(row -> {
			assertThat(row).containsEntry("deviceId", "phone-shared01").containsEntry("punches", 4);
			assertThat((List<Map<String, Object>>) row.get("employees")).hasSize(3);
		});
		var two = rest.exchange(path + "&minEmployees=2", HttpMethod.GET, auth(adminToken, null), LIST).getBody();
		assertThat(two).extracting(r -> r.get("deviceId")).containsExactly("phone-shared01", "phone-pair0002");
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE).minusDays(30), HttpMethod.GET, auth(adminToken, null), LIST).getBody()).isEmpty();
	}

	@Test void kioskOnlyPunchLinksEmployeeToKioskWithoutDeviceNode() {
		UUID a = employee(), kiosk = UUID.randomUUID();
		publish(event(UUID.randomUUID(), a, null, kiosk, noon));
		await().atMost(Duration.ofSeconds(30)).until(() -> count("MATCH (:Employee {tenantId: $t})-[r:PUNCHED_AT]->(:Kiosk {tenantId: $t}) RETURN count(r)") == 1);
		assertThat(count("MATCH (d:Device {tenantId: $t}) RETURN count(d)")).isZero();
	}

	@Test void validatesAndEnforcesPermission() {
		String base = "/api/graph/tenants/" + tenant + "/devices/shared?date=" + LocalDate.now(ZONE);
		assertThat(rest.exchange(base, HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(base, HttpMethod.GET, auth(login(EMPLOYEE_ROLE), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base + "&minEmployees=1", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/devices/shared", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test void reconcileRestoresMissingPunchesAndDropsVoidedOnes() {
		UUID a = employee(), b = employee();
		UUID kept = insertPunch(a, "phone-recon001"), voided = insertPunch(b, "phone-recon001");
		// Neo4j chưa có gì (mô phỏng event mất): đối soát phải bổ sung cả hai lượt.
		var first = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(adminToken, null), Map.class);
		assertThat(first.getStatusCode()).as("%s", first.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(count(PUNCHED)).isEqualTo(2);
		assertThat(count(AGGREGATES)).isEqualTo(2);

		// HR hủy một log ở Postgres: đồ thị còn cạnh cũ cho tới lần đối soát kế tiếp.
		UUID user = jdbc.queryForObject("SELECT id FROM users WHERE employee_id IN (SELECT id FROM employees WHERE tenant_id = ?) LIMIT 1", UUID.class, tenant);
		jdbc.update("INSERT INTO attendance_punch_voids (id, tenant_id, punch_id, reason, voided_by, created_at, updated_at) VALUES (?, ?, ?, 'nhầm', ?, now(), now())", UUID.randomUUID(), tenant, voided, user);
		rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(adminToken, null), Map.class);
		assertThat(count(PUNCHED)).isEqualTo(1);
		assertThat(cypher("MATCH (:Employee {tenantId: $t})-[r:PUNCHED]->() RETURN r.punchId AS id").getFirst().get("id").asString()).isEqualTo(kept.toString());
		assertThat(count(AGGREGATES)).as("cạnh gộp của log bị hủy được dựng lại").isEqualTo(1);
	}

	private UUID insertPunch(UUID employee, String device) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, source, direction, external_event_id, occurred_at, device_id, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 'GPS', 'IN', ?, ?, ?, now(), now())", id, tenant, employee, "e-" + id, java.sql.Timestamp.from(noon.minusSeconds(60)), device);
		return id;
	}
}
