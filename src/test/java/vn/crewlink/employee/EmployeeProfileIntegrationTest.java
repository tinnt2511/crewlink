package vn.crewlink.employee;

import static org.assertj.core.api.Assertions.assertThat;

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

class EmployeeProfileIntegrationTest extends AbstractIntegrationTest {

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
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenantId, "CL-" + tenantId, "Công ty Test");
		accessToken = seedUserAndLogin();
	}

	private String seedUserAndLogin() {
		UUID userId = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		String rawPassword = "Pass@" + userId;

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
	void testCreateAndGetEmployeeSuccess() {
		String empCode = "EMP-" + UUID.randomUUID().toString().substring(0, 8);
		Map<String, Object> createReq = Map.of(
				"tenantId", tenantId.toString(),
				"code", empCode,
				"fullName", "Nguyễn Văn Test",
				"birthDate", "1992-05-15",
				"phone", "0912345678",
				"email", "test.emp@crewlink.vn",
				"hiredAt", "2024-01-01"
		);

		ResponseEntity<Map> createResp = rest.postForEntity("/api/employees", authorized(createReq), Map.class);
		assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(createResp.getBody()).isNotNull();
		String empId = (String) createResp.getBody().get("id");
		assertThat(empId).isNotNull();
		assertThat(createResp.getBody().get("fullName")).isEqualTo("Nguyễn Văn Test");

		// Lấy chi tiết nhân viên
		ResponseEntity<Map> getResp = rest.exchange("/api/employees/" + empId, HttpMethod.GET, authorized(null), Map.class);
		assertThat(getResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(getResp.getBody().get("code")).isEqualTo(empCode);

		// Cập nhật nhân viên
		Map<String, Object> updateReq = Map.of(
				"fullName", "Nguyễn Văn Đã Cập Nhật",
				"birthDate", "1992-05-15",
				"phone", "0988888888",
				"email", "updated.emp@crewlink.vn",
				"status", "ACTIVE"
		);
		ResponseEntity<Map> updateResp = rest.exchange("/api/employees/" + empId, HttpMethod.PUT, authorized(updateReq), Map.class);
		assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(updateResp.getBody().get("fullName")).isEqualTo("Nguyễn Văn Đã Cập Nhật");
		assertThat(updateResp.getBody().get("phone")).isEqualTo("0988888888");
	}

	@Test
	void testSearchEmployeesList() {
		String empCode = "SEARCH-" + UUID.randomUUID().toString().substring(0, 6);
		jdbc.update("""
				INSERT INTO employees (id, tenant_id, code, full_name, birth_date, hired_at, status)
				VALUES (?, ?, ?, 'Trần Văn Tìm Kiếm', '1995-10-10', '2023-01-01', 'ACTIVE')
				""", UUID.randomUUID(), tenantId, empCode);

		ResponseEntity<List> listResp = rest.exchange(
				"/api/employees?tenantId=" + tenantId + "&keyword=Tìm Kiếm",
				HttpMethod.GET,
				authorized(null),
				List.class
		);
		assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(listResp.getBody()).isNotEmpty();
	}

	@Test
	void testCreateEmployeeValidationError() {
		// Thiếu trường bắt buộc code và fullName
		Map<String, Object> invalidReq = Map.of(
				"tenantId", tenantId.toString(),
				"hiredAt", "2024-01-01"
		);
		ResponseEntity<Map> resp = rest.postForEntity("/api/employees", authorized(invalidReq), Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test
	void testUnauthorizedWhenNoToken() {
		ResponseEntity<Map> resp = rest.getForEntity("/api/employees", Map.class);
		assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
