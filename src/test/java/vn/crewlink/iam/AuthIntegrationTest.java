package vn.crewlink.iam;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Đăng nhập số điện thoại + mật khẩu, refresh token xoay vòng, và phát hiện
 * tái sử dụng refresh token đã bị thay thế (FR-IAM-03).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
class AuthIntegrationTest {

	@Container
	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

	// Không có luồng nào trong test này chạm Neo4j, nhưng graph.internal.Neo4jConfig
	// tạo Driver bean lúc khởi động context nên vẫn cần một Neo4j khả dụng để trỏ tới.
	@Container
	static final Neo4jContainer NEO4J = new Neo4jContainer("neo4j:5-community");

	@DynamicPropertySource
	static void neo4jProperties(DynamicPropertyRegistry registry) {
		registry.add("crewlink.neo4j.uri", NEO4J::getBoltUrl);
		registry.add("crewlink.neo4j.username", () -> "neo4j");
		registry.add("crewlink.neo4j.password", NEO4J::getAdminPassword);
	}

	@Autowired
	private TestRestTemplate rest;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PasswordEncoder passwordEncoder;

	private String phone;
	private String rawPassword;

	@BeforeEach
	void seedUser() {
		UUID userId = UUID.randomUUID();
		phone = "09" + (10000000L + Math.abs(userId.getLeastSignificantBits() % 90000000L));
		rawPassword = "Test@" + userId;

		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwordEncoder.encode(rawPassword));
	}

	@Test
	void loginWithCorrectCredentialsReturnsTokenPair() {
		ResponseEntity<Map> response = login(phone, rawPassword);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).containsKeys("accessToken", "refreshToken", "expiresIn");
		assertThat(response.getBody().get("tokenType")).isEqualTo("Bearer");
	}

	@Test
	void loginWithWrongPasswordReturnsUnauthorized() {
		ResponseEntity<Map> response = login(phone, "sai-mat-khau");

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void loginWithUnknownPhoneReturnsUnauthorized() {
		ResponseEntity<Map> response = login("0000000000", rawPassword);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void refreshRotatesTokenAndInvalidatesThePreviousOne() {
		String firstRefreshToken = (String) login(phone, rawPassword).getBody().get("refreshToken");

		ResponseEntity<Map> refreshed = rest.postForEntity(
				"/api/auth/refresh", Map.of("refreshToken", firstRefreshToken), Map.class);
		assertThat(refreshed.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(refreshed.getBody().get("refreshToken")).isNotEqualTo(firstRefreshToken);

		// Refresh token đầu tiên đã bị xoay vòng — dùng lại phải bị từ chối.
		ResponseEntity<Map> reused = rest.postForEntity(
				"/api/auth/refresh", Map.of("refreshToken", firstRefreshToken), Map.class);
		assertThat(reused.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void reusingARotatedRefreshTokenRevokesTheWholeChain() {
		String firstRefreshToken = (String) login(phone, rawPassword).getBody().get("refreshToken");
		String secondRefreshToken = (String) rest.postForEntity(
				"/api/auth/refresh", Map.of("refreshToken", firstRefreshToken), Map.class).getBody().get("refreshToken");

		// Tái sử dụng token đã bị xoay vòng (firstRefreshToken) là dấu hiệu bị lộ —
		// toàn bộ chuỗi, kể cả secondRefreshToken còn hợp lệ, phải bị thu hồi.
		rest.postForEntity("/api/auth/refresh", Map.of("refreshToken", firstRefreshToken), Map.class);

		ResponseEntity<Map> afterCompromise = rest.postForEntity(
				"/api/auth/refresh", Map.of("refreshToken", secondRefreshToken), Map.class);
		assertThat(afterCompromise.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test
	void logoutRevokesTheRefreshToken() {
		String refreshToken = (String) login(phone, rawPassword).getBody().get("refreshToken");

		ResponseEntity<Void> logout = rest.postForEntity(
				"/api/auth/logout", Map.of("refreshToken", refreshToken), Void.class);
		assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

		ResponseEntity<Map> afterLogout = rest.postForEntity(
				"/api/auth/refresh", Map.of("refreshToken", refreshToken), Map.class);
		assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	private ResponseEntity<Map> login(String phone, String password) {
		return rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", password), Map.class);
	}
}
