package vn.crewlink.graph.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import vn.crewlink.support.AbstractIntegrationTest;

class GraphBackfillIntegrationTest extends AbstractIntegrationTest {
	@Autowired Driver neo4j;

	@Test void backfillConvertsIsoGuardToEpochNanosAndDerivesTenantFromNeighbours() {
		String tenant = UUID.randomUUID().toString(), unit = UUID.randomUUID().toString(), employee = UUID.randomUUID().toString();
		try (var session = neo4j.session()) {
			session.run("""
					CREATE (e:Employee {id: $e})-[:ASSIGNED_TO {occurredAt: '2026-01-01T00:00:00.5Z'}]->(o:OrgUnit {id: $o, tenantId: $t, occurredAt: '2026-01-01T00:00:00.5Z'})
					""", Map.of("e", employee, "o", unit, "t", tenant)).consume();
			for (String statement : GraphConstraints.BACKFILL) session.run(statement).consume();
			var row = session.run("MATCH (e:Employee {id: $e})-[r:ASSIGNED_TO]->(o:OrgUnit) RETURN e.tenantId AS tenant, o.at AS oat, r.at AS rat",
					Map.of("e", employee)).single();
			long expected = java.time.Instant.parse("2026-01-01T00:00:00.5Z").getEpochSecond() * 1_000_000_000L + 500_000_000L;
			assertThat(row.get("tenant").asString()).isEqualTo(tenant);
			assertThat(row.get("oat").asLong()).isEqualTo(expected);
			assertThat(row.get("rat").asLong()).isEqualTo(expected);
			session.run("MATCH (n) WHERE n.id IN [$e, $o] DETACH DELETE n", Map.of("e", employee, "o", unit)).consume();
		}
	}
}
