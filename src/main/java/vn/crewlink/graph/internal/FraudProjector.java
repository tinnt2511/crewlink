package vn.crewlink.graph.internal;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.crewlink.attendance.PunchDeviceObserved;

/** Phản chiếu lần chấm có định danh thiết bị sang Neo4j (sau commit, qua outbox); Postgres vẫn là nguồn gốc. */
@Component
class FraudProjector {
	private final FraudGraphWriter writer;
	FraudProjector(FraudGraphWriter writer) { this.writer = writer; }

	@ApplicationModuleListener
	void on(PunchDeviceObserved event) { writer.record(event); }
}
