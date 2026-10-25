package vn.crewlink.graph.internal;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vn.crewlink.events.EventGraphQuery;
import vn.crewlink.groups.GroupMembershipQuery;

/**
 * Đối soát phần nhóm/sự kiện của MỘT công ty, gọi từ {@link GraphReconciliationService}: so tập khoá node/cạnh giữa
 * Postgres và Neo4j, rồi đồng bộ lại đúng những nhóm/sự kiện bị lệch bằng {@link SocialGraphWriter} (đọc trạng thái mới
 * dưới khoá, nên không ghi đè thay đổi xảy ra trong lúc đối soát). Đây cũng là cách nạp dữ liệu có từ trước khi có projector.
 */
@Component
class SocialReconciler {
	private static final Logger log = LoggerFactory.getLogger(SocialReconciler.class);
	/** Mỗi dòng: khoá so sánh + nhóm/sự kiện sở hữu khoá đó (để biết phải đồng bộ lại cái nào). */
	private static final String NEO_KEYS = """
			MATCH (n:Group {tenantId: $tenantId}) RETURN 'Group:' + n.id AS k, 'G' AS kind, n.id AS owner
			UNION ALL
			MATCH (n:Event {tenantId: $tenantId}) RETURN 'Event:' + n.id + '>' + coalesce(n.status, '') AS k, 'E' AS kind, n.id AS owner
			UNION ALL
			MATCH (e:Employee)-[r:MEMBER_OF]->(g:Group {tenantId: $tenantId})
			RETURN 'MEMBER_OF:' + e.id + '>' + g.id + '>' + coalesce(r.role, '') AS k, 'G' AS kind, g.id AS owner
			UNION ALL
			MATCH (e:Employee)-[r:ATTENDS]->(ev:Event {tenantId: $tenantId})
			RETURN 'ATTENDS:' + e.id + '>' + ev.id + '>' + toString(r.going) + '>' + toString(r.checkedIn) AS k, 'E' AS kind, ev.id AS owner
			""";
	private final GroupMembershipQuery groups;
	private final EventGraphQuery events;
	private final Neo4jReader neo4j;
	private final SocialGraphWriter writer;

	SocialReconciler(GroupMembershipQuery groups, EventGraphQuery events, Neo4jReader neo4j, SocialGraphWriter writer) {
		this.groups = groups; this.events = events; this.neo4j = neo4j; this.writer = writer;
	}

	/** Trả về số khoá lệch trước khi sửa. */
	int reconcile(UUID tenantId) {
		Map<String, String> pg = new HashMap<>(), neo = new HashMap<>();
		for (UUID id : groups.activeGroupIds(tenantId)) pg.put("Group:" + id, "G" + id);
		for (GroupMembershipQuery.Membership m : groups.membershipSnapshot(tenantId))
			pg.put("MEMBER_OF:" + m.employeeId() + ">" + m.groupId() + ">" + m.role(), "G" + m.groupId());
		for (EventGraphQuery.EventGraphState e : events.snapshot(tenantId)) {
			pg.put("Event:" + e.eventId() + ">" + e.status(), "E" + e.eventId());
			for (EventGraphQuery.Participant p : e.participants())
				pg.put("ATTENDS:" + p.employeeId() + ">" + e.eventId() + ">" + p.going() + ">" + p.checkedIn(), "E" + e.eventId());
		}
		for (Record r : neo4j.read(NEO_KEYS, Map.of("tenantId", tenantId.toString())))
			neo.put(r.get("k").asString(), r.get("kind").asString() + r.get("owner").asString());

		Set<String> stale = new HashSet<>();
		int drift = 0;
		for (var e : pg.entrySet()) if (!neo.containsKey(e.getKey())) { drift++; stale.add(e.getValue()); }
		for (var e : neo.entrySet()) if (!pg.containsKey(e.getKey())) { drift++; stale.add(e.getValue()); }
		if (drift == 0) return 0;
		log.info("Đối soát nhóm/sự kiện công ty {}: lệch {} khoá, đồng bộ lại {} nhóm/sự kiện", tenantId, drift, stale.size());
		for (String owner : List.copyOf(stale)) {
			UUID id = UUID.fromString(owner.substring(1));
			if (owner.charAt(0) == 'G') writer.syncGroup(tenantId, id);
			else writer.syncEvent(tenantId, id);
		}
		return drift;
	}
}
