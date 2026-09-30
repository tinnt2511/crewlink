package vn.crewlink.support;

import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
	protected static final Neo4jContainer NEO4J = new Neo4jContainer("neo4j:5-community");

	static {
		POSTGRES.start();
		NEO4J.start();
	}

	@DynamicPropertySource
	static void configureDynamicProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("crewlink.neo4j.uri", NEO4J::getBoltUrl);
		registry.add("crewlink.neo4j.username", () -> "neo4j");
		registry.add("crewlink.neo4j.password", NEO4J::getAdminPassword);
	}
}
