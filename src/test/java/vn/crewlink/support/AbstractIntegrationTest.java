package vn.crewlink.support;

import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.neo4j.Neo4jContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class dùng chung Singleton Testcontainers cho toàn bộ integration test suite.
 * Tái sử dụng cùng 1 instance Postgres và Neo4j giúp tăng tốc độ test và tránh cạn kiệt tài nguyên Docker.
 */
import vn.crewlink.CrewlinkApplication;

@SpringBootTest(classes = CrewlinkApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
public abstract class AbstractIntegrationTest {

	protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");
	// Tránh Neo4j tự chọn heap lớn khi nhiều dự án Docker cùng chạy trên máy dev.
	protected static final Neo4jContainer NEO4J = new Neo4jContainer("neo4j:5-community")
			.withEnv("NEO4J_server_memory_heap_initial__size", "128m")
			.withEnv("NEO4J_server_memory_heap_max__size", "256m")
			.withEnv("NEO4J_server_memory_pagecache_size", "128m")
			.withStartupTimeout(java.time.Duration.ofMinutes(5));

	// Redis thật để kiểm chứng cache phạm vi dữ liệu (graph) và invalidate, thay vì chạy với Redis vắng mặt.
	protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7").withExposedPorts(6379);

	static {
		POSTGRES.start();
		NEO4J.start();
		REDIS.start();
	}

	@DynamicPropertySource
	static void configureDynamicProperties(DynamicPropertyRegistry registry) {
		// application.yml không còn secret mặc định (fail-fast), test tự cấp khoá riêng.
		registry.add("crewlink.jwt.secret", () -> "test-only-jwt-secret-0123456789abcdef0123456789abcdef");
		registry.add("crewlink.employee.national-id-key", () -> java.util.Base64.getEncoder().encodeToString(new byte[32]));
		registry.add("crewlink.mfa.encryption-key", () -> java.util.Base64.getEncoder().encodeToString(new byte[32]));
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("spring.data.redis.host", REDIS::getHost);
		registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
		registry.add("crewlink.neo4j.uri", NEO4J::getBoltUrl);
		registry.add("crewlink.neo4j.username", () -> "neo4j");
		registry.add("crewlink.neo4j.password", NEO4J::getAdminPassword);
	}
}
