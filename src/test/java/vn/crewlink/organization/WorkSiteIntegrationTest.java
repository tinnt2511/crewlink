package vn.crewlink.organization;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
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

class WorkSiteIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private UUID tenantId;
	private String accessToken;

	private static final UUID HR_ROLE_ID = UUID.fromString("00000000-0000-0000-0001-000000000002");

	@BeforeEach
	void setUp() {
		tenantId = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "TENANT-" + tenantId, "Công ty Test WorkSite");
		accessToken = seedUserAndLogin();
	}

	private String seedUserAndLogin() {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String rawPassword = "WorkSitePass@" + userId;

		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
		jdbc.update("""
				INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from)
				VALUES (?, ?, ?, 'COMPANY', ?)
				""", UUID.randomUUID(), userId, HR_ROLE_ID, LocalDate.now().minusDays(1));

		Map<String, Object> loginReq = Map.of("phone", phone, "password", rawPassword);
		ResponseEntity<Map> resp = rest.postForEntity("/api/auth/login", loginReq, Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) resp.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> authorized(T body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(accessToken);
		return new HttpEntity<>(body, headers);
	}

	@Test
	void testCreateAndGetWorkSiteSuccess() {
		Map<String, Object> createReq = Map.of(
				"tenantId", tenantId.toString(),
				"name", "Công Trường Cầu Vàng",
				"address", "Đà Nẵng",
				"lat", 16.0544,
				"lng", 108.2022,
				"radiusM", 350
		);

		ResponseEntity<Map> createResp = rest.postForEntity(
				"/api/organizations/worksites",
				authorized(createReq),
				Map.class
		);
		assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(createResp.getBody()).isNotNull();
		String siteId = (String) createResp.getBody().get("id");
		assertThat(siteId).isNotNull();
		assertThat(createResp.getBody().get("name")).isEqualTo("Công Trường Cầu Vàng");
		assertThat(createResp.getBody().get("radiusM")).isEqualTo(350);

		// Lấy chi tiết WorkSite
		ResponseEntity<Map> getResp = rest.exchange(
				"/api/organizations/worksites/" + siteId,
				HttpMethod.GET,
				authorized(null),
				Map.class
		);
		assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(getResp.getBody().get("address")).isEqualTo("Đà Nẵng");

		// Cập nhật WorkSite
		Map<String, Object> updateReq = Map.of(
				"name", "Công Trường Cầu Vàng Mở Rộng",
				"address", "Đà Nẵng - Giai đoạn 2",
				"lat", 16.0544,
				"lng", 108.2022,
				"radiusM", 500,
				"status", "ACTIVE"
		);
		ResponseEntity<Map> updateResp = rest.exchange(
				"/api/organizations/worksites/" + siteId,
				HttpMethod.PUT,
				authorized(updateReq),
				Map.class
		);
		assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(updateResp.getBody().get("name")).isEqualTo("Công Trường Cầu Vàng Mở Rộng");
		assertThat(updateResp.getBody().get("radiusM")).isEqualTo(500);
	}

	@Test
	void testListWorkSitesByTenant() {
		jdbc.update("""
				INSERT INTO work_sites (id, tenant_id, name, address, radius_m, status)
				VALUES (?, ?, 'Địa điểm Test List', 'Hà Nội', 200, 'ACTIVE')
				""", UUID.randomUUID(), tenantId);

		ResponseEntity<List> listResp = rest.exchange(
				"/api/organizations/worksites?tenantId=" + tenantId,
				HttpMethod.GET,
				authorized(null),
				List.class
		);
		assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(listResp.getBody()).isNotEmpty();
	}

	@Test
	void testCreateWorkSiteValidationError() {
		// Thiếu name
		Map<String, Object> invalidReq = Map.of(
				"tenantId", tenantId.toString()
		);
		ResponseEntity<Map> resp = rest.postForEntity(
				"/api/organizations/worksites",
				authorized(invalidReq),
				Map.class
		);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}
}
