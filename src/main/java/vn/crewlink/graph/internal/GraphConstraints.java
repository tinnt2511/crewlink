package vn.crewlink.graph.internal;

import java.util.List;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Tạo constraint/index Neo4j lúc khởi động (idempotent). Neo4j không sẵn sàng thì chỉ cảnh báo — ứng dụng vẫn
 * khởi động vì Neo4j chỉ là read model; constraint sẽ được tạo ở lần khởi động sau.
 * <p>
 * Khóa duy nhất theo {@code id} (UUIDv7 toàn cục), không kèm {@code tenantId}: projector điều động hiện có MERGE theo
 * id và event của chúng không mang tenant.
 */
@Component
class GraphConstraints implements ApplicationRunner {
	private static final Logger log = LoggerFactory.getLogger(GraphConstraints.class);
	static final List<String> STATEMENTS = List.of(
			"CREATE CONSTRAINT employee_id IF NOT EXISTS FOR (n:Employee) REQUIRE n.id IS UNIQUE",
			"CREATE CONSTRAINT org_unit_id IF NOT EXISTS FOR (n:OrgUnit) REQUIRE n.id IS UNIQUE",
			"CREATE CONSTRAINT work_site_id IF NOT EXISTS FOR (n:WorkSite) REQUIRE n.id IS UNIQUE",
			"CREATE CONSTRAINT skill_id IF NOT EXISTS FOR (n:Skill) REQUIRE n.id IS UNIQUE",
			"CREATE CONSTRAINT line_id IF NOT EXISTS FOR (n:Line) REQUIRE n.id IS UNIQUE",
			"CREATE CONSTRAINT shift_slot_id IF NOT EXISTS FOR (n:ShiftSlot) REQUIRE n.id IS UNIQUE",
			"CREATE INDEX employee_tenant IF NOT EXISTS FOR (n:Employee) ON (n.tenantId)",
			"CREATE INDEX shift_slot_tenant_date IF NOT EXISTS FOR (n:ShiftSlot) ON (n.tenantId, n.date)");
	private final Driver driver;
	GraphConstraints(Driver driver) { this.driver = driver; }

	@Override
	public void run(ApplicationArguments args) {
		try (Session session = driver.session()) {
			for (String statement : STATEMENTS) session.run(statement).consume();
		}
		catch (RuntimeException ex) {
			log.warn("Không tạo được constraint Neo4j (bỏ qua, read model chạy ở chế độ degrade): {}", ex.getMessage());
		}
	}
}
