package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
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
 * Phát hiện chấm hộ bằng đồ thị: event {@link PunchDeviceObserved} → Neo4j → job phân tích → nghi vấn trong Postgres.
 * Bộ dữ liệu giả lập cài sẵn 10 cặp chấm hộ, 1 cụm 3 người và nhân viên bình thường; yêu cầu nghiệm thu: bắt được ≥ 90% cặp cài sẵn.
 */
@SuppressWarnings("unchecked")
class FraudGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired PlatformTransactionManager transactions;
	private UUID tenant;
	private String hrToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "FRAUD-" + tenant);
		for (String code : new String[] {"ATTENDANCE_AUDIT", "GRAPH_FRAUD_DETECT"}) {
			String module = code.startsWith("GRAPH") ? "graph" : "attendance";
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, module);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		hrToken = login(HR, employee("HR1"));
	}

	private UUID employee(String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')", id, tenant, code, code, LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID role, UUID employeeId) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); if (jwt != null) headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private void punch(UUID employee, String device, Instant at) {
		new TransactionTemplate(transactions).executeWithoutResult(status -> publisher.publishEvent(
				new PunchDeviceObserved(tenant, UUID.randomUUID(), employee, device, "GPS", null, null, at)));
	}

	private long punched() {
		try (var session = neo4j.session()) {
			return session.run("MATCH (:Employee {tenantId: $t})-[r:PUNCHED]->(:Device {tenantId: $t}) RETURN count(r)", Map.of("t", tenant.toString())).single().get(0).asLong();
		}
	}

	private List<Map<String, Object>> suspects(String query) {
		var response = rest.exchange("/api/attendance/tenants/" + tenant + "/fraud-suspects" + query, HttpMethod.GET, auth(hrToken, null), LIST);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	private Map<String, Object> detect() {
		var response = rest.postForEntity("/api/graph/tenants/" + tenant + "/fraud/detect", auth(hrToken, null), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	@Test void catchesPlantedProxyPunchPairsAndClusterWithExplanation() {
		Instant base = Instant.now().minus(Duration.ofDays(3));
		List<UUID[]> planted = new ArrayList<>();
		long expected = 0;
		for (int i = 0; i < 10; i++) {
			UUID a = employee("A" + i), b = employee("B" + i);
			planted.add(new UUID[] {a, b});
			for (int day = 0; day < 3; day++) {
				punch(a, "phone-pair-" + i, base.plus(Duration.ofDays(day)));
				punch(b, "phone-pair-" + i, base.plus(Duration.ofDays(day)).plusSeconds(20));
				expected += 2;
			}
		}
		// Cụm 3 người: x-y và y-z chấm hộ nhau, x và z không chung máy trực tiếp.
		UUID x = employee("X"), y = employee("Y"), z = employee("Z");
		for (int day = 0; day < 3; day++) {
			punch(x, "phone-xy", base.plus(Duration.ofDays(day)).plusSeconds(100)); punch(y, "phone-xy", base.plus(Duration.ofDays(day)).plusSeconds(110));
			punch(y, "phone-yz", base.plus(Duration.ofDays(day)).plusSeconds(200)); punch(z, "phone-yz", base.plus(Duration.ofDays(day)).plusSeconds(215));
			expected += 4;
		}
		// Nhân viên bình thường: mỗi người một máy, và một người hiếm khi chấm cùng máy đồng nghiệp (dưới ngưỡng 3 lần).
		for (int i = 0; i < 20; i++) punch(employee("N" + i), "phone-solo-" + i, base.plus(Duration.ofHours(i)));
		UUID lender = employee("L1"), borrower = employee("L2");
		punch(lender, "phone-once", base.plusSeconds(500)); punch(borrower, "phone-once", base.plusSeconds(510));
		expected += 2 + 20;
		long total = expected;
		await().atMost(Duration.ofSeconds(30)).until(() -> punched() == total);

		Map<String, Object> report = detect();
		assertThat(report).containsEntry("pairs", 12).containsEntry("clusters", 1);

		List<Map<String, Object>> found = suspects("?status=OPEN");
		long caught = planted.stream().filter(p -> found.stream().anyMatch(s -> s.get("kind").equals("CO_PUNCH_PAIR")
				&& ((List<?>) s.get("employeeIds")).containsAll(List.of(p[0].toString(), p[1].toString())))).count();
		assertThat(caught).as("cặp cài sẵn bị bắt").isGreaterThanOrEqualTo(9);
		assertThat(found).filteredOn(s -> s.get("kind").equals("CO_PUNCH_CLUSTER")).singleElement().satisfies(cluster -> {
			assertThat((List<Object>) cluster.get("employeeIds")).containsExactlyInAnyOrder(x.toString(), y.toString(), z.toString());
			assertThat((Double) cluster.get("riskScore")).isEqualTo(3.0 * 6);
		});
		// Người cho mượn máy đúng một lần chỉ là SHARED_DEVICE (cần xem lại), không phải cặp đồng chấm.
		assertThat(found).filteredOn(s -> s.get("kind").equals("SHARED_DEVICE") && ((List<?>) s.get("employeeIds")).contains(lender.toString())).hasSize(1);
		assertThat(found).noneMatch(s -> s.get("kind").equals("CO_PUNCH_PAIR") && ((List<?>) s.get("employeeIds")).contains(lender.toString()));

		// Mỗi cảnh báo có đường dẫn giải thích: thiết bị, thời điểm, số lần.
		var pair = found.stream().filter(s -> s.get("kind").equals("CO_PUNCH_PAIR")).findFirst().orElseThrow();
		Map<?, ?> evidence = (Map<?, ?>) pair.get("evidence");
		assertThat(evidence.get("count")).isEqualTo(3);
		assertThat((List<?>) evidence.get("devices")).hasSize(1);
		assertThat((List<?>) evidence.get("samples")).hasSize(3).allSatisfy(sample -> assertThat((Map<Object, Object>) sample).containsKeys("device", "tsA", "tsB", "gapSeconds"));

		// Chạy lại không sinh bản sao.
		detect();
		assertThat(suspects("")).hasSameSizeAs(found);
	}

	@Test void resolvedSuspectIsNotReopenedByNextRunAndRoleChecksApply() {
		Instant base = Instant.now().minus(Duration.ofDays(1));
		UUID a = employee("A"), b = employee("B");
		for (int i = 0; i < 3; i++) { punch(a, "phone-ab", base.plusSeconds(i * 3600L)); punch(b, "phone-ab", base.plusSeconds(i * 3600L + 5)); }
		await().atMost(Duration.ofSeconds(30)).until(() -> punched() == 6);
		detect();
		var pair = suspects("?status=OPEN").stream().filter(s -> s.get("kind").equals("CO_PUNCH_PAIR")).findFirst().orElseThrow();
		String path = "/api/attendance/tenants/" + tenant + "/fraud-suspects/" + pair.get("id") + "/resolve";

		assertThat(rest.postForEntity(path, auth(null, Map.of("status", "RESOLVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity(path, auth(hrToken, Map.of("status", "OPEN")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.postForEntity(path.replace(pair.get("id").toString(), UUID.randomUUID().toString()), auth(hrToken, Map.of("status", "RESOLVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		String employeeToken = login(EMPLOYEE_ROLE, employee("E1"));
		assertThat(rest.postForEntity(path, auth(employeeToken, Map.of("status", "RESOLVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.postForEntity("/api/graph/tenants/" + tenant + "/fraud/detect", auth(employeeToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		var resolved = rest.postForEntity(path, auth(hrToken, Map.of("status", "DISMISSED", "note", "Anh em ruột dùng chung máy")), Map.class);
		assertThat(resolved.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(resolved.getBody()).containsEntry("status", "DISMISSED");
		assertThat(rest.postForEntity(path, auth(hrToken, Map.of("status", "RESOLVED")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		detect();
		assertThat(suspects("?status=OPEN")).noneMatch(s -> s.get("id").equals(pair.get("id")));
		assertThat(suspects("?status=DISMISSED")).anyMatch(s -> s.get("id").equals(pair.get("id")));
	}
}
