package vn.crewlink.organization;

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

import vn.crewlink.support.AbstractIntegrationTest;

class OrgUnitIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Driver neo4jDriver;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID tenantId;
	private String accessToken;

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@BeforeEach
	void seed() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "TENANT-" + tenantId, "Cong ty Test");
		accessToken = seedUserAndLogin();
	}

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
	void treeAndHistoryPreserveParentHeadAndExclusiveDateBoundary() {
		UUID oldHead = UUID.randomUUID();
		UUID newHead = UUID.randomUUID();
		for (UUID head : List.of(oldHead, newHead)) {
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name) VALUES (?, ?, ?, ?)",
					head, tenantId, head.toString(), "Trưởng đơn vị");
		}
		String parentId = createUnit("HQ", "Trụ sở", null, null);
		String childId = createUnit("DEP", "Tên cũ", parentId, oldHead);
		LocalDate boundary = LocalDate.now().plusDays(10);
		var updated = rest.postForEntity("/api/organizations/units/" + childId + "/version",
				authorized(Map.of("name", "Tên mới", "headEmployeeId", newHead,
						"effectiveFrom", boundary.toString())), Map.class);
		assertThat(updated.getStatusCode()).isEqualTo(HttpStatus.OK);

		List<Map> past = treeAt(boundary.minusDays(1));
		assertThat(past).hasSize(1);
		Map child = ((List<Map>) past.getFirst().get("children")).getFirst();
		assertThat(child).containsEntry("name", "Tên cũ").containsEntry("parentId", parentId)
				.containsEntry("headEmployeeId", oldHead.toString());
		List<Map> future = treeAt(boundary);
		assertThat(future).hasSize(2);
		assertThat(future.getFirst()).containsEntry("id", childId).containsEntry("name", "Tên mới")
				.containsEntry("parentId", null).containsEntry("headEmployeeId", newHead.toString());
		assertThat(treeAt(LocalDate.of(1999, 1, 1))).isEmpty();

		var history = rest.exchange("/api/organizations/units/" + childId + "/versions",
				org.springframework.http.HttpMethod.GET, authorized(null), List.class);
		assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Map> versions = history.getBody();
		assertThat(versions).hasSize(2);
		assertThat(versions.getFirst()).containsEntry("name", "Tên mới")
				.containsEntry("headEmployeeId", newHead.toString());
		assertThat(versions.get(1)).containsEntry("effectiveTo", boundary.toString())
				.containsEntry("parentId", parentId).containsEntry("headEmployeeId", oldHead.toString());
		assertThat(jdbc.queryForObject("SELECT effective_to FROM org_unit_versions WHERE org_unit_id = ? AND name = ?",
				LocalDate.class, UUID.fromString(childId), "Tên cũ")).isEqualTo(boundary);
	}

	@Test
	void chartReadEndpointsRejectInvalidUnauthenticatedAndForbiddenRequests() {
		String tree = "/api/organizations/units/tree";
		assertThat(rest.getForEntity(tree, Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(tree + "?atDate=invalid", org.springframework.http.HttpMethod.GET,
				authorized(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/organizations/units/" + UUID.randomUUID() + "/versions",
				org.springframework.http.HttpMethod.GET, authorized(null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);

		UUID user = UUID.randomUUID();
		String phone = "no-role-" + user;
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				user, phone.substring(0, 30), passwordEncoder.encode("NoRole@123"));
		var login = rest.postForEntity("/api/auth/login",
				Map.of("phone", phone.substring(0, 30), "password", "NoRole@123"), Map.class);
		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		accessToken = (String) login.getBody().get("accessToken");
		for (String path : List.of(tree, "/api/organizations/units/" + UUID.randomUUID() + "/versions")) {
			assertThat(rest.exchange(path, org.springframework.http.HttpMethod.GET, authorized(null), Map.class)
					.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		}
	}

	private String createUnit(String code, String name, String parentId, UUID head) {
		Map<String, Object> body = new java.util.HashMap<>();
		body.put("tenantId", tenantId);
		body.put("code", code);
		body.put("name", name);
		body.put("parentId", parentId);
		body.put("headEmployeeId", head);
		body.put("effectiveFrom", "2000-01-01");
		var response = rest.postForEntity("/api/organizations/units", authorized(body), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		return (String) response.getBody().get("id");
	}

	private List<Map> treeAt(LocalDate date) {
		var response = rest.exchange("/api/organizations/units/tree?tenantId=" + tenantId + "&atDate=" + date,
				org.springframework.http.HttpMethod.GET, authorized(null), List.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	@Test
	void createOrgUnitAndReorganizeVersionProjectsToNeo4j() {
		// 1. Tạo OrgUnit gốc
		Map<String, Object> createReq = Map.of(
				"tenantId", tenantId,
				"code", "DEP-TECH",
				"name", "Phong Cong Nghe",
				"effectiveFrom", LocalDate.now().minusMonths(2).toString());

		ResponseEntity<Map> createRes = rest.postForEntity(
				"/api/organizations/units", authorized(createReq), Map.class);

		assertThat(createRes.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		String orgUnitIdStr = (String) createRes.getBody().get("id");
		UUID orgUnitId = UUID.fromString(orgUnitIdStr);

		// Kiểm tra Neo4j đồng bộ node OrgUnit
		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> records = session.run(
						"MATCH (o:OrgUnit {id: $id}) RETURN o.name AS name, o.code AS code",
						Map.of("id", orgUnitId.toString())).list();
				assertThat(records).hasSize(1);
				assertThat(records.get(0).get("name").asString()).isEqualTo("Phong Cong Nghe");
				assertThat(records.get(0).get("code").asString()).isEqualTo("DEP-TECH");
			}
		});

		// 2. Tạo OrgUnit cha
		Map<String, Object> parentReq = Map.of(
				"tenantId", tenantId,
				"code", "HQ",
				"name", "Tru So Chinh",
				"effectiveFrom", LocalDate.now().minusYears(1).toString());

		ResponseEntity<Map> parentRes = rest.postForEntity(
				"/api/organizations/units", authorized(parentReq), Map.class);
		UUID parentId = UUID.fromString((String) parentRes.getBody().get("id"));

		// 3. Cập nhật phiên bản mới cho OrgUnit: đổi tên và gán parentId
		LocalDate newEffectiveFrom = LocalDate.now().plusDays(1);
		Map<String, Object> updateVersionReq = Map.of(
				"name", "Khoi Cong Nghe & Chuyen Doi So",
				"parentId", parentId,
				"effectiveFrom", newEffectiveFrom.toString());

		ResponseEntity<Map> updateRes = rest.postForEntity(
				"/api/organizations/units/{id}/version", authorized(updateVersionReq), Map.class, orgUnitId);

		assertThat(updateRes.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(updateRes.getBody()).containsEntry("name", "Khoi Cong Nghe & Chuyen Doi So");

		// Kiểm tra Postgres: chỉ có 1 version active
		Integer openVersions = jdbc.queryForObject(
				"SELECT count(*) FROM org_unit_versions WHERE org_unit_id = ? AND effective_to IS NULL",
				Integer.class, orgUnitId);
		assertThat(openVersions).isEqualTo(1);

		// Kiểm tra Neo4j: node được cập nhật tên mới và có quan hệ PARENT_OF từ parentId
		Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			try (Session session = neo4jDriver.session()) {
				List<Record> records = session.run(
						"MATCH (p:OrgUnit {id: $parentId})-[:PARENT_OF]->(c:OrgUnit {id: $childId}) " +
						"RETURN c.name AS childName",
						Map.of("parentId", parentId.toString(), "childId", orgUnitId.toString())).list();
				assertThat(records).hasSize(1);
				assertThat(records.get(0).get("childName").asString()).isEqualTo("Khoi Cong Nghe & Chuyen Doi So");
			}
		});
	}
}
