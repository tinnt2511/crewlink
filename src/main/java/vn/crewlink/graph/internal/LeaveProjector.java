package vn.crewlink.graph.internal;

import java.util.Map;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.leave.LeaveDecided;
import vn.crewlink.leave.LeaveKinds;

/**
 * Chiếu kỳ nghỉ thành {@code (:Employee)-[:ON_LEAVE {active, at}]->(:LeavePeriod {kind, from, to})}. Chỉ các loại làm vắng mặt cả
 * ngày ({@link LeaveKinds#ABSENCE}); node kỳ nghỉ dùng chung giữa các nhân viên cùng loại và cùng khoảng ngày. Đơn bị từ chối
 * (hoặc đến sau khi đã có kết quả mới hơn) để {@code active=false} thay vì xóa cạnh, nên event cũ đến muộn không làm sống lại kỳ nghỉ.
 */
@Component
class LeaveProjector {
	private static final String ON_LEAVE = """
			MERGE (e:Employee {tenantId: $tenantId, id: $employeeId})
			MERGE (p:LeavePeriod {tenantId: $tenantId, id: $periodId})
			ON CREATE SET p.kind = $kind, p.from = $from, p.to = $to
			MERGE (e)-[r:ON_LEAVE]->(p)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.active = $active, r.at = $at
			""";
	private final Driver driver;
	LeaveProjector(Driver driver) { this.driver = driver; }

	@ApplicationModuleListener
	void on(LeaveDecided event) {
		if (!LeaveKinds.ABSENCE.contains(event.kind())) return;
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event));
		}
	}

	static void apply(TransactionContext tx, LeaveDecided e) {
		String tenant = e.tenantId().toString(), employee = e.employeeId().toString();
		long at = GraphKeys.nanos(e.occurredAt());
		GraphKeys.adopt(tx, "Employee", employee, tenant);
		// `to` là ngày nghỉ cuối cùng (bao gồm), khác với khoảng hiệu lực loại trừ ở điều động/ủy quyền.
		tx.run(ON_LEAVE, Map.of("tenantId", tenant, "employeeId", employee, "periodId", e.kind() + "|" + e.startDate() + "|" + e.endDate(),
				"kind", e.kind(), "from", e.startDate().toString(), "to", e.endDate().toString(), "active", "APPROVED".equals(e.outcome()), "at", at));
		GraphKeys.touchEmployees(tx, tenant, java.util.List.of(employee), at);
	}
}
