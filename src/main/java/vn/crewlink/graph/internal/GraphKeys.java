package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.Map;
import org.neo4j.driver.TransactionContext;

/** Quy ước khóa/guard dùng chung cho mọi projector. */
final class GraphKeys {
	private GraphKeys() {}

	/** Guard thứ tự event: epoch nano của {@code occurredAt}, so sánh số học (không so chuỗi ISO). */
	static long nanos(Instant instant) { return instant.getEpochSecond() * 1_000_000_000L + instant.getNano(); }

	/**
	 * Node tạo trước khi khóa là {@code (tenantId, id)} có thể chưa có tenantId; gán tenant cho node đó trước khi
	 * MERGE theo khóa mới để không sinh bản sao thứ hai. Chỉ gán cho node chưa có tenant nên không đổi tenant của ai.
	 */
	static void adopt(TransactionContext tx, String label, String id, String tenantId) {
		tx.run("MATCH (n:" + label + " {id: $id}) WHERE n.tenantId IS NULL SET n.tenantId = $tenantId",
				Map.of("id", id, "tenantId", tenantId));
	}

	/** Đánh dấu node Employee vừa được event/đối soát chạm tới (dùng để dọn node mồ côi mà không xóa nhầm node mới). */
	static void touchEmployees(TransactionContext tx, String tenantId, java.util.Collection<String> ids, long at) {
		if (ids.isEmpty()) return;
		tx.run("MATCH (n:Employee {tenantId: $tenantId}) WHERE n.id IN $ids "
				+ "SET n.at = CASE WHEN coalesce(n.at, -1) < $at THEN $at ELSE n.at END",
				Map.of("tenantId", tenantId, "ids", new java.util.ArrayList<>(ids), "at", at));
	}
}
