package vn.crewlink.employee;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.neo4j.Neo4jContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Luồng điều động đầy đủ: API -&gt; đóng assignment cũ / mở assignment mới
 * (effective dating) trong Postgres -&gt; {@link EmployeeAssignmentChanged}
 * qua outbox của Spring Modulith -&gt; projector cập nhật Neo4j (ERD §5.2).
 */
import vn.crewlink.support.AbstractIntegrationTest;

class EmployeeAssignmentIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Driver neo4jDriver;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID employeeId;
	private UUID orgUnitHq;
	private UUID orgUnitSiteB;
	private UUID positionId;
	private UUID workSiteId;
	private UUID initialAssignmentId;
	private String accessToken;

	// Role HR seed sẵn ở V5__seed_iam_reference_data.sql — có quyền EMPLOYEE_ASSIGNMENT_WRITE.
	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@BeforeEach
	void seed() {
		UUID tenantId = UUID.randomUUID();
		orgUnitHq = UUID.randomUUID();
		orgUnitSiteB = UUID.randomUUID();
		UUID jobLevelId = UUID.randomUUID();
		positionId = UUID.randomUUID();
		workSiteId = UUID.randomUUID();
		employeeId = UUID.randomUUID();

		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "CL-" + tenantId, "CrewLink Co");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", orgUnitHq, tenantId, "HQ");
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", orgUnitSiteB, tenantId, "SITE-B");
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, ?, ?)", jobLevelId, "STAFF-" + jobLevelId,
				"Nhan vien", 1);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, ?, ?)",
				positionId, orgUnitSiteB, jobLevelId, "Ky su cong truong", 5);
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name, radius_m) VALUES (?, ?, ?, ?)", workSiteId, tenantId,
				"Cong truong B", 100);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, ?, ?, ?)", employeeId,
				tenantId, "NV-" + employeeId, "Nguyen Van X", LocalDate.now().minusYears(1));

		// Assignment hiện tại (chính thức, tại HQ), đang mở — sẽ bị đóng khi điều động.
		initialAssignmentId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from)
				VALUES (?, ?, ?, ?, ?, ?)
				""", initialAssignmentId, employeeId, orgUnitHq, positionId, "PRIMARY", LocalDate.now().minusMonths(6));

		accessToken = seedUserAndLogin();
	}

	/** Tạo 1 user (role HR) trực tiếp qua JdbcTemplate rồi đăng nhập thật qua API — không seed token/JWT thủ công. */
	private String seedUserAndLogin() {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String rawPassword = "Test@" + userId;

		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
		jdbc.update("""
				INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from)
				VALUES (?, ?, ?, 'COMPANY', ?)
				""", UUID.randomUUID(), userId, HR_ROLE_ID, LocalDate.now().minusDays(1));

		Map<String, Object> loginRequest = Map.of("phone", phone, "password", rawPassword);
		ResponseEntity<Map> response = rest.postForEntity("/api/auth/login", loginRequest, Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> authorized(T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(accessToken);
		return new HttpEntity<>(body, headers);
	}

	@Test
	void reassigningEmployeeClosesOldAssignmentAndProjectsToNeo4j() {
		LocalDate effectiveFrom = LocalDate.now().plusDays(7);
		UUID currentWorkSiteId = UUID.randomUUID();
		jdbc.update("""
				INSERT INTO work_sites (id, tenant_id, name, radius_m)
				SELECT ?, tenant_id, 'Cong truong hien tai', 100 FROM employees WHERE id = ?
				""", currentWorkSiteId, employeeId);
		jdbc.update("UPDATE employee_assignments SET work_site_id = ? WHERE id = ?", currentWorkSiteId, initialAssignmentId);
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"workSiteId", workSiteId,
				"assignmentType", "TEMPORARY_TRANSFER",
				"effectiveFrom", effectiveFrom.toString(),
				"reason", "Dieu dong sang cong truong B");

		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", authorized(request), Map.class, employeeId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(response.getBody()).containsEntry("orgUnitId", orgUnitSiteB.toString());

		// Postgres: assignment cũ đã đóng đúng ngày, assignment mới mở đúng ngày, không chồng lấn.
		Integer openCount = jdbc.queryForObject(
				"SELECT count(*) FROM employee_assignments WHERE employee_id = ? AND effective_to IS NULL",
				Integer.class, employeeId);
		assertThat(openCount).isEqualTo(1);

		Integer closedAtNewStart = jdbc.queryForObject(
				"SELECT count(*) FROM employee_assignments WHERE employee_id = ? AND org_unit_id = ? AND effective_to = ?",
				Integer.class, employeeId, orgUnitHq, effectiveFrom);
		assertThat(closedAtNewStart).isEqualTo(1);

		// Neo4j: projector chạy async (@ApplicationModuleListener) sau khi transaction
		// Postgres commit — dùng .list() thay vì .single() vì .single() ném
		// NoSuchRecordException (không phải AssertionError) khi chưa có dữ liệu,
		// nên Awaitility không retry được, nó fail ngay ở lần thử đầu tiên.
		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> records = session.run(
						"MATCH (e:Employee {id: $employeeId})-[r:ASSIGNED_TO]->(o:OrgUnit) RETURN o.id AS orgUnitId, r.effectiveFrom AS effectiveFrom",
						Map.of("employeeId", employeeId.toString())).list();

				assertThat(records).hasSize(2);
				assertThat(records.stream().map(row -> row.get("orgUnitId").asString()))
						.contains(orgUnitHq.toString(), orgUnitSiteB.toString());
				assertThat(records.stream().map(row -> row.get("effectiveFrom").asString()))
						.contains(effectiveFrom.toString());
			}
		});

		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> currentSite = session.run(
						"MATCH (e:Employee {id: $employeeId})-[:WORKS_AT]->(w:WorkSite {id: $workSiteId}) RETURN w",
						Map.of("employeeId", employeeId.toString(), "workSiteId", currentWorkSiteId.toString())).list();
				List<Record> futureSite = session.run(
						"MATCH (e:Employee {id: $employeeId})-[:WORKS_AT]->(w:WorkSite {id: $workSiteId}) RETURN w",
						Map.of("employeeId", employeeId.toString(), "workSiteId", workSiteId.toString())).list();
				assertThat(currentSite).hasSize(1);
				assertThat(futureSite).isEmpty();
			}
		});
	}

	@Test
	void reassigningUnknownEmployeeReturnsNotFound() {
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "PRIMARY",
				"effectiveFrom", LocalDate.now().toString());

		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", authorized(request), Map.class, UUID.randomUUID());

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void reassigningInThePastSplitsTheAssignmentTimeline() {
		LocalDate effectiveFrom = LocalDate.now().minusMonths(3);
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "PRIMARY",
				"effectiveFrom", effectiveFrom.toString());

		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", authorized(request), Map.class, employeeId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(response.getBody()).containsEntry("effectiveFrom", effectiveFrom.toString());

		List<LocalDate> ends = jdbc.query(
				"SELECT effective_to FROM employee_assignments WHERE employee_id = ? ORDER BY effective_from",
				(rs, row) -> rs.getObject(1, LocalDate.class), employeeId);
		List<LocalDate> starts = jdbc.query(
				"SELECT effective_from FROM employee_assignments WHERE employee_id = ? ORDER BY effective_from",
				(rs, row) -> rs.getObject(1, LocalDate.class), employeeId);
		assertThat(starts).hasSize(2);
		assertThat(ends.get(0)).isEqualTo(effectiveFrom);
		assertThat(starts.get(1)).isEqualTo(effectiveFrom);
		assertThat(ends.get(1)).isNull();
	}

	@Test
	void reassigningEffectiveTodayClosesTheCurrentAssignmentToday() {
		LocalDate effectiveFrom = LocalDate.now();
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "PRIMARY",
				"effectiveFrom", effectiveFrom.toString());

		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", authorized(request), Map.class, employeeId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		Integer closedAtToday = jdbc.queryForObject(
				"SELECT count(*) FROM employee_assignments WHERE employee_id = ? AND effective_to = ?",
				Integer.class, employeeId, effectiveFrom);
		Integer startsToday = jdbc.queryForObject(
				"SELECT count(*) FROM employee_assignments WHERE employee_id = ? AND effective_from = ? AND effective_to IS NULL",
				Integer.class, employeeId, effectiveFrom);
		assertThat(closedAtToday).isEqualTo(1);
		assertThat(startsToday).isEqualTo(1);
	}

	@Test
	void reassigningWithoutTokenReturnsUnauthorized() {
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "PRIMARY",
				"effectiveFrom", LocalDate.now().toString());

		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", request, Map.class, employeeId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void assignmentHistoryCanBeFilteredByEffectiveDate() {
		ResponseEntity<List> response = rest.exchange(
				"/api/employees/{employeeId}/assignments?from={from}&to={to}",
				org.springframework.http.HttpMethod.GET, authorized(null), List.class, employeeId,
				LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).hasSize(1);
	}

	@Test
	void correctingAssignmentUpdatesDetailsAndWritesAuditWithoutChangingEffectiveDate() {
		LocalDate effectiveFrom = LocalDate.now().minusMonths(6);
		try (Session session = neo4jDriver.session()) {
			session.executeWriteWithoutResult(tx -> tx.run("""
					MERGE (e:Employee {id: $employeeId})
					MERGE (o:OrgUnit {id: $orgUnitId})
					CREATE (e)-[:ASSIGNED_TO {
						assignmentId: $assignmentId, assignmentType: 'PRIMARY',
						effectiveFrom: $effectiveFrom, at: 0, canceled: false
					}]->(o)
					""", Map.of(
					"employeeId", employeeId.toString(),
					"orgUnitId", orgUnitHq.toString(),
					"assignmentId", initialAssignmentId.toString(),
					"effectiveFrom", effectiveFrom.toString())));
		}
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"workSiteId", workSiteId,
				"assignmentType", "TEMPORARY_TRANSFER",
				"reason", "Sửa theo quyết định đã đính chính");

		ResponseEntity<Map> response = rest.exchange(
				"/api/employees/{employeeId}/assignments/{assignmentId}",
				org.springframework.http.HttpMethod.PUT, authorized(request), Map.class, employeeId, initialAssignmentId);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).containsEntry("orgUnitId", orgUnitSiteB.toString())
				.containsEntry("effectiveFrom", effectiveFrom.toString())
				.containsEntry("status", "ACTIVE");
		Map<String, Object> audit = jdbc.queryForMap("""
				SELECT action, changed_fields, actor_user_id FROM audit_entries
				WHERE aggregate_type = 'EMPLOYEE_ASSIGNMENT' AND aggregate_id = ?
				ORDER BY occurred_at DESC LIMIT 1
				""", initialAssignmentId);
		assertThat(audit.get("action")).isEqualTo("UPDATED");
		assertThat((String) audit.get("changed_fields")).contains("orgUnitId", "reason");
		assertThat(audit.get("actor_user_id")).isNotNull();

		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> records = session.run("""
						MATCH (e:Employee {id: $employeeId})-[r:ASSIGNED_TO {assignmentId: $assignmentId}]->()
						RETURN endNode(r).id AS orgUnitId, r.canceled AS canceled, r.effectiveFrom AS effectiveFrom
						""", Map.of("employeeId", employeeId.toString(), "assignmentId", initialAssignmentId.toString())).list();
				assertThat(records).hasSize(1);
				assertThat(records.getFirst().get("canceled").asBoolean()).isFalse();
				assertThat(records.getFirst().get("orgUnitId").asString()).isEqualTo(orgUnitSiteB.toString());
				assertThat(records.getFirst().get("effectiveFrom").asString()).isEqualTo(effectiveFrom.toString());
			}
		});
	}

	@Test
	void cancelingTransferPreservesHistoryRestoresPreviousTimelineAndProjectsCanceledState() {
		LocalDate effectiveFrom = LocalDate.now().plusDays(7);
		Map<String, Object> create = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "TEMPORARY_TRANSFER",
				"effectiveFrom", effectiveFrom.toString(),
				"reason", "Điều động tạm thời");
		ResponseEntity<Map> created = rest.postForEntity(
				"/api/employees/{employeeId}/assignments", authorized(create), Map.class, employeeId);
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String assignmentId = (String) created.getBody().get("id");

		ResponseEntity<Map> canceled = rest.postForEntity(
				"/api/employees/{employeeId}/assignments/{assignmentId}/cancel",
				authorized(Map.of("reason", "Quyết định bị thu hồi")), Map.class, employeeId, assignmentId);

		assertThat(canceled.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(canceled.getBody()).containsEntry("status", "CANCELED")
				.containsEntry("cancellationReason", "Quyết định bị thu hồi");
		assertThat(jdbc.queryForObject("SELECT status FROM employee_assignments WHERE id = ?",
				String.class, UUID.fromString(assignmentId))).isEqualTo("CANCELED");
		assertThat(jdbc.queryForObject("SELECT effective_to FROM employee_assignments WHERE id = ?",
				LocalDate.class, initialAssignmentId)).isNull();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_assignments WHERE employee_id = ? AND status = 'ACTIVE'",
				Integer.class, employeeId)).isEqualTo(1);
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM audit_entries WHERE aggregate_type = 'EMPLOYEE_ASSIGNMENT'
				  AND aggregate_id = ? AND action = 'CANCELED'
				""", Integer.class, UUID.fromString(assignmentId))).isEqualTo(1);

		ResponseEntity<List> history = rest.exchange("/api/employees/{employeeId}/assignments",
				org.springframework.http.HttpMethod.GET, authorized(null), List.class, employeeId);
		assertThat(history.getBody()).hasSize(2);

		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> canceledEdges = session.run("""
						MATCH (e:Employee {id: $employeeId})-[r:ASSIGNED_TO {assignmentId: $assignmentId}]->()
						RETURN r.canceled AS canceled
						""", Map.of("employeeId", employeeId.toString(), "assignmentId", assignmentId)).list();
				assertThat(canceledEdges).hasSize(1);
				assertThat(canceledEdges.getFirst().get("canceled").asBoolean()).isTrue();
				List<Record> activeEdges = session.run("""
						MATCH (e:Employee {id: $employeeId})-[r:ASSIGNED_TO]->()
						WHERE coalesce(r.canceled, false) = false AND r.effectiveFrom <= $today
						  AND (r.effectiveTo IS NULL OR r.effectiveTo > $today)
						RETURN r.assignmentId AS assignmentId
						""", Map.of("employeeId", employeeId.toString(), "today", LocalDate.now().toString())).list();
				assertThat(activeEdges).extracting(row -> row.get("assignmentId").asString())
						.containsExactly(initialAssignmentId.toString());
			}
		});
	}

	@Test
	void correctingUnknownAssignmentReturnsNotFound() {
		Map<String, Object> request = Map.of(
				"orgUnitId", orgUnitSiteB,
				"positionId", positionId,
				"assignmentType", "PRIMARY");
		ResponseEntity<Map> response = rest.exchange(
				"/api/employees/{employeeId}/assignments/{assignmentId}",
				org.springframework.http.HttpMethod.PUT, authorized(request), Map.class, employeeId, UUID.randomUUID());
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test
	void cancelingWithoutTokenReturnsUnauthorized() {
		ResponseEntity<Map> response = rest.postForEntity(
				"/api/employees/{employeeId}/assignments/{assignmentId}/cancel",
				Map.of("reason", "Yêu cầu hủy"), Map.class, employeeId, initialAssignmentId);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
