package vn.crewlink.graph.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "crewlink.neo4j")
record Neo4jProperties(String uri, String username, String password) {
}
