package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.workflow.DelegationChanged;

/**
 * Chiếu ủy quyền phê duyệt thành {@code (:Employee)-[:DELEGATES_TO {delegationId, effectiveFrom, effectiveTo, active}]->(:Employee)}.
 * Event theo tài khoản (user) nhưng đồ thị xoay quanh Employee (cây tổ chức, REPORTS_TO), nên tài khoản được quy về nhân viên
 * qua {@link UserDirectory}; bên không gắn nhân viên thì không có node để nối và bị bỏ qua (có log). Thu hồi giữ cạnh với
 * {@code active=false} để event cũ đến muộn không làm sống lại ủy quyền. Cạnh định danh theo {@code delegationId}.
 */
@Component
class DelegationProjector {
	private static final Logger log = LoggerFactory.getLogger(DelegationProjector.class);
	private static final String DELEGATE = """
			MERGE (a:Employee {tenantId: $tenantId, id: $principal})
			MERGE (b:Employee {tenantId: $tenantId, id: $delegate})
			MERGE (a)-[r:DELEGATES_TO {delegationId: $delegationId}]->(b)
			WITH r WHERE coalesce(r.at, -1) <= $at
			SET r.effectiveFrom = $effectiveFrom, r.effectiveTo = $effectiveTo, r.active = NOT $revoked, r.at = $at
			""";
	private final Driver driver;
	private final UserDirectory users;
	DelegationProjector(Driver driver, UserDirectory users) { this.driver = driver; this.users = users; }

	@ApplicationModuleListener
	void on(DelegationChanged event) {
		Map<UUID, UUID> employees = users.employeesOfUsers(List.of(event.principalUserId(), event.delegateUserId()));
		UUID principal = employees.get(event.principalUserId()), delegate = employees.get(event.delegateUserId());
		if (principal == null || delegate == null) {
			log.info("Bỏ qua ủy quyền {}: tài khoản không gắn nhân viên", event.delegationId());
			return;
		}
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(tx -> apply(tx, event, principal, delegate));
		}
	}

	static void apply(TransactionContext tx, DelegationChanged e, UUID principal, UUID delegate) {
		String tenant = e.tenantId().toString();
		GraphKeys.adopt(tx, "Employee", principal.toString(), tenant);
		GraphKeys.adopt(tx, "Employee", delegate.toString(), tenant);
		Map<String, Object> p = new HashMap<>();
		p.put("tenantId", tenant); p.put("principal", principal.toString()); p.put("delegate", delegate.toString());
		p.put("delegationId", e.delegationId().toString()); p.put("effectiveFrom", e.effectiveFrom().toString());
		p.put("effectiveTo", e.effectiveTo() == null ? null : e.effectiveTo().toString()); p.put("revoked", e.revoked());
		p.put("at", GraphKeys.nanos(e.occurredAt()));
		tx.run(DELEGATE, p);
		GraphKeys.touchEmployees(tx, tenant, List.of(principal.toString(), delegate.toString()), GraphKeys.nanos(e.occurredAt()));
	}
}
