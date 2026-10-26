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
 * Chuẩn bị Neo4j lúc khởi động, theo thứ tự: backfill dữ liệu cũ → bỏ constraint cũ theo {@code id} → tạo constraint
 * duy nhất {@code (tenantId, id)} và index {@code id}. Tất cả idempotent. Neo4j không sẵn sàng thì chỉ cảnh báo —
 * ứng dụng vẫn khởi động vì Neo4j chỉ là read model; bước này chạy lại ở lần khởi động sau.
 * <p>
 * Constraint nhiều thuộc tính chỉ có hiệu lực khi mọi thuộc tính khác null, nên node cũ chưa có {@code tenantId}
 * được gán tenant từ node lân cận (nếu suy ra được) trước khi tạo constraint; phần còn lại được projector gán khi
 * có event mới ({@link GraphKeys#adopt}) hoặc job đối soát.
 */
@Component
class GraphConstraints implements ApplicationRunner {
	private static final Logger log = LoggerFactory.getLogger(GraphConstraints.class);
	private static final String EPOCH_NANOS = "datetime(%1$s.occurredAt).epochSeconds * 1000000000 + datetime(%1$s.occurredAt).nanosecond";
	static final List<String> BACKFILL = List.of(
			// Thống nhất guard: projector cũ so sánh occurredAt (chuỗi ISO), nay dùng at (epoch nano).
			"MATCH (n) WHERE (n:OrgUnit OR n:WorkSite) AND n.at IS NULL AND n.occurredAt IS NOT NULL SET n.at = " + EPOCH_NANOS.formatted("n"),
			"MATCH ()-[r]->() WHERE type(r) IN ['PARENT_OF', 'ASSIGNED_TO', 'WORKS_AT', 'REPORTS_TO'] AND r.at IS NULL AND r.occurredAt IS NOT NULL SET r.at = " + EPOCH_NANOS.formatted("r"),
			// Cây tổ chức theo hiệu lực: cạnh cũ (chưa có phiên bản) được coi là đang hiệu lực từ đầu; đối soát sẽ dựng lại lịch sử đầy đủ rồi dọn cạnh 'legacy'.
			"MATCH ()-[r:PARENT_OF]->() WHERE r.versionId IS NULL SET r.versionId = 'legacy', r.effectiveFrom = '0001-01-01', r.effectiveTo = null",
			"MATCH ()-[r:MANAGES]->() WHERE r.versionId IS NULL SET r.versionId = 'legacy'",
			// Tenant suy ra từ node lân cận đã có tenant.
			"MATCH (e:Employee)-[:ASSIGNED_TO]->(o:OrgUnit) WHERE e.tenantId IS NULL AND o.tenantId IS NOT NULL SET e.tenantId = o.tenantId",
			"MATCH (o:OrgUnit)-[:PARENT_OF]-(p:OrgUnit) WHERE o.tenantId IS NULL AND p.tenantId IS NOT NULL SET o.tenantId = p.tenantId",
			"MATCH (e:Employee)-[:WORKS_AT]->(w:WorkSite) WHERE e.tenantId IS NULL AND w.tenantId IS NOT NULL SET e.tenantId = w.tenantId");
	static final List<String> LABELS = List.of("Employee", "OrgUnit", "WorkSite", "Skill", "Line", "ShiftSlot", "PayComponent", "FormulaVersion", "LeavePeriod", "Variable", "Policy", "Position", "Company", "PayrollRun", "PayslipLine", "TimesheetSnapshot", "DailyAttendance", "PunchLog", "Request", "Roster", "Adjustment", "Group", "Event", "Device", "WifiBSSID", "Kiosk");
	static final List<String> STATEMENTS;
	static {
		var statements = new java.util.ArrayList<String>();
		for (String label : LABELS) {
			String snake = label.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase();
			statements.add("DROP CONSTRAINT " + snake + "_id IF EXISTS");
			statements.add("CREATE CONSTRAINT " + snake + "_tenant_id IF NOT EXISTS FOR (n:" + label + ") REQUIRE (n.tenantId, n.id) IS UNIQUE");
			statements.add("CREATE INDEX " + snake + "_id_idx IF NOT EXISTS FOR (n:" + label + ") ON (n.id)");
		}
		statements.add("CREATE CONSTRAINT graph_lock_id IF NOT EXISTS FOR (n:GraphLock) REQUIRE n.id IS UNIQUE");
		statements.add("CREATE INDEX employee_tenant IF NOT EXISTS FOR (n:Employee) ON (n.tenantId)");
		statements.add("CREATE INDEX payslip_line_component_version IF NOT EXISTS FOR (n:PayslipLine) ON (n.tenantId, n.componentCode, n.formulaVersion)");
		statements.add("CREATE INDEX daily_attendance_employee_date IF NOT EXISTS FOR (n:DailyAttendance) ON (n.tenantId, n.employeeId, n.workDate)");
		statements.add("CREATE INDEX punched_ts IF NOT EXISTS FOR ()-[r:PUNCHED]-() ON (r.ts)");
		statements.add("CREATE INDEX pay_component_tenant_code IF NOT EXISTS FOR (n:PayComponent) ON (n.tenantId, n.code)");
		statements.add("CREATE INDEX shift_slot_tenant_date IF NOT EXISTS FOR (n:ShiftSlot) ON (n.tenantId, n.date)");
		STATEMENTS = List.copyOf(statements);
	}
	private final Driver driver;
	GraphConstraints(Driver driver) { this.driver = driver; }

	@Override
	public void run(ApplicationArguments args) {
		try (Session session = driver.session()) {
			for (String statement : BACKFILL) session.run(statement).consume();
			for (String statement : STATEMENTS) session.run(statement).consume();
		}
		catch (RuntimeException ex) {
			log.warn("Không chuẩn bị được Neo4j (bỏ qua, read model chạy ở chế độ degrade): {}", ex.getMessage());
		}
	}
}
