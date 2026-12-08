package vn.crewlink.graph.internal;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(Neo4jProperties.class)
class Neo4jConfig {

	@Bean(destroyMethod = "close")
	Driver neo4jDriver(Neo4jProperties properties) {
		return CypherLogging.wrap(GraphDatabase.driver(properties.uri(),
				AuthTokens.basic(properties.username(), properties.password())));
	}
}
