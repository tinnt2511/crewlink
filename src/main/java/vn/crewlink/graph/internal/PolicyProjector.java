package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.Map;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.policy.PolicyChanged;
import vn.crewlink.policy.PolicyTargetTypes;

/**
 * Chiếu chính sách thành {@code (:Policy {type, name, value})-[:APPLIES_TO {assignmentId, level, effectiveFrom, effectiveTo}]->(target)}
 * với target là Employee / Position / OrgUnit / Company (cấp công ty) theo {@code (tenantId, id)}. Event mang trạng thái đầy đủ nên cạnh
 * được thay thế cả tập (xóa cũ, MERGE mới); guard {@code at} bỏ qua event cũ hơn. Node đích chưa có được MERGE sẵn dạng placeholder.
 */
@Component
class PolicyProjector {
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String POLICY = """
			MERGE (p:Policy {tenantId: $tenantId, id: $policyId})
			WITH p WHERE coalesce(p.at, -1) <= $at
			SET p.type = $type, p.name = $name, p.value = $value, p.at = $at
			WITH p
			OPTIONAL MATCH (p)-[old:APPLIES_TO]->() DELETE old
			""";
	private static final Map<String, String> LABELS = Map.of(PolicyTargetTypes.EMPLOYEE, "Employee", PolicyTargetTypes.POSITION, "Position",
			PolicyTargetTypes.ORG_UNIT, "OrgUnit", PolicyTargetTypes.TENANT, "Company");
	private final Driver driver;
	PolicyProjector(Driver driver) { this.driver = driver; }

	@ApplicationModuleListener
	void on(PolicyChanged event) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
	}

	static void apply(TransactionContext tx, PolicyChanged e) {
		String tenant = e.tenantId().toString(), policy = e.policyId().toString();
		long at = GraphKeys.nanos(e.occurredAt());
		Map<String, Object> p = new HashMap<>();
		p.put("tenantId", tenant); p.put("policyId", policy); p.put("type", e.type()); p.put("name", e.name()); p.put("at", at);
		try { p.put("value", JSON.writeValueAsString(e.value() == null ? Map.of() : e.value())); }
		catch (JsonProcessingException ex) { throw new IllegalStateException("Giá trị chính sách không serialize được", ex); }
		tx.run(POLICY, p);
		for (PolicyChanged.Assignment a : e.assignments()) {
			String label = LABELS.get(a.targetType());
			if (label == null) continue;
			if (!label.equals("Company")) GraphKeys.adopt(tx, label, a.targetId().toString(), tenant);
			Map<String, Object> q = new HashMap<>();
			q.put("tenantId", tenant); q.put("policyId", policy); q.put("targetId", a.targetId().toString()); q.put("assignmentId", a.assignmentId().toString());
			q.put("level", a.targetType()); q.put("effectiveFrom", a.effectiveFrom().toString());
			q.put("effectiveTo", a.effectiveTo() == null ? null : a.effectiveTo().toString()); q.put("at", at);
			// label lấy từ bảng cố định phía trên, không từ dữ liệu người dùng
			tx.run("MATCH (p:Policy {tenantId: $tenantId, id: $policyId}) WHERE p.at = $at "
					+ "MERGE (x:" + label + " {tenantId: $tenantId, id: $targetId}) "
					+ "MERGE (p)-[r:APPLIES_TO {assignmentId: $assignmentId}]->(x) "
					+ "SET r.level = $level, r.effectiveFrom = $effectiveFrom, r.effectiveTo = $effectiveTo, r.at = $at", q);
		}
	}
}
