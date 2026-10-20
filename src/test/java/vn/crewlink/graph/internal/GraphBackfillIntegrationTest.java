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

	@Test void legacyParentAndManagerEdgesGetAVersionKeyAndAnOpenWindow() {
		String tenant = UUID.randomUUID().toString(), parent = UUID.randomUUID().toString(), child = UUID.randomUUID().toString(), head = UUID.randomUUID().toString();
		try (var session = neo4j.session()) { // cạnh do phiên bản cũ tạo: không versionId, PARENT_OF không có khoảng hiệu lực
			session.run("CREATE (p:OrgUnit {tenantId: $t, id: $p}), (c:OrgUnit {tenantId: $t, id: $c}), (e:Employee {tenantId: $t, id: $h}) "
					+ "CREATE (p)-[:PARENT_OF {at: 1}]->(c) CREATE (e)-[:MANAGES {effectiveFrom: '2020-01-01', at: 1}]->(c)", Map.of("t", tenant, "p", parent, "c", child, "h", head)).consume();
			for (String statement : GraphConstraints.BACKFILL) session.run(statement).consume();
			var row = session.run("MATCH (:OrgUnit {id: $p})-[r:PARENT_OF]->(:OrgUnit {id: $c}) MATCH (:Employee {id: $h})-[m:MANAGES]->(:OrgUnit {id: $c}) "
					+ "RETURN r.versionId AS pv, r.effectiveFrom AS pf, r.effectiveTo AS pt, m.versionId AS mv, m.effectiveFrom AS mf", Map.of("p", parent, "c", child, "h", head)).single();
			assertThat(row.get("pv").asString()).isEqualTo("legacy");
			assertThat(row.get("pf").asString()).isEqualTo("0001-01-01");   // coi là đang hiệu lực từ đầu để ngày quá khứ vẫn tra được
			assertThat(row.get("pt").isNull()).isTrue();
			assertThat(row.get("mv").asString()).isEqualTo("legacy");
			assertThat(row.get("mf").asString()).isEqualTo("2020-01-01");    // giữ nguyên khoảng sẵn có
			session.run("MATCH (n) WHERE n.id IN [$p, $c, $h] DETACH DELETE n", Map.of("p", parent, "c", child, "h", head)).consume();
		}
	}
}
