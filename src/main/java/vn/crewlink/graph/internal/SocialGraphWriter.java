package vn.crewlink.graph.internal;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.TransactionContext;
import org.neo4j.driver.exceptions.ServiceUnavailableException;
import org.neo4j.driver.exceptions.SessionExpiredException;
import org.springframework.stereotype.Component;
import vn.crewlink.events.EventGraphQuery;
import vn.crewlink.graph.GraphUnavailableException;
import vn.crewlink.groups.GroupMembershipQuery;

/**
 * Ghi phần đồ thị "quan hệ xã hội" của nhóm và sự kiện:
 * {@code (:Employee)-[:MEMBER_OF {role}]->(:Group)}, {@code (:Group)-[:HOSTS]->(:Event)} và
 * {@code (:Employee)-[:ATTENDS {going, checkedIn}]->(:Event)}.
 * <p>
 * Khác các projector khác (event mang trọn trạng thái), event của groups/events chỉ mang khoá: mỗi lần đồng bộ đọc lại
 * trạng thái HIỆN HÀNH từ Postgres rồi thay cả tập cạnh của nhóm/sự kiện đó. Việc đọc diễn ra SAU khi giữ khoá
 * {@code (:GraphLock {id: 'social:' + tenant})}, nên hai lần đồng bộ chạy song song không thể ghi đè trạng thái mới bằng
 * trạng thái cũ: lần ghi sau luôn đọc dữ liệu đã commit mới nhất. Bản tin lặp lại hoặc đến muộn vì thế vô hại.
 * Đồ thị chỉ lưu khoá, vai trò và số buổi; không lưu tên nhóm, tiêu đề hay mô tả sự kiện.
 */
@Component
class SocialGraphWriter {
	private static final String LOCK = "MERGE (l:GraphLock {id: $lockId}) SET l.version = coalesce(l.version, 0) + 1";
	private static final String ADOPT_EMPLOYEES = "MATCH (n:Employee) WHERE n.id IN $ids AND n.tenantId IS NULL SET n.tenantId = $tenantId";
	private static final String DELETE_GROUP = "MATCH (g:Group {tenantId: $tenantId, id: $groupId}) DETACH DELETE g";
	private static final String UPSERT_GROUP = """
			MERGE (g:Group {tenantId: $tenantId, id: $groupId})
			SET g.at = $at
			WITH g
			OPTIONAL MATCH (g)<-[r:MEMBER_OF]-(e:Employee)
			WHERE NOT e.id IN $memberIds
			DELETE r
			""";
	private static final String MEMBERS = """
			MATCH (g:Group {tenantId: $tenantId, id: $groupId})
			UNWIND $members AS m
			MERGE (e:Employee {tenantId: $tenantId, id: m.id})
			MERGE (e)-[r:MEMBER_OF]->(g)
			SET r.role = m.role, r.at = $at
			""";
	private static final String DELETE_EVENT = "MATCH (ev:Event {tenantId: $tenantId, id: $eventId}) DETACH DELETE ev";
	private static final String UPSERT_EVENT = """
			MERGE (ev:Event {tenantId: $tenantId, id: $eventId})
			SET ev.groupId = $groupId, ev.audience = $audience, ev.type = $type, ev.status = $status, ev.at = $at
			WITH ev
			OPTIONAL MATCH (ev)<-[h:HOSTS]-()
			DELETE h
			WITH DISTINCT ev
			OPTIONAL MATCH (ev)<-[r:ATTENDS]-(e:Employee)
			WHERE NOT e.id IN $participantIds
			DELETE r
			WITH DISTINCT ev
			OPTIONAL MATCH (g:Group {tenantId: $tenantId, id: $groupId})
			FOREACH (_ IN CASE WHEN g IS NULL THEN [] ELSE [1] END | MERGE (g)-[:HOSTS]->(ev))
			""";
	private static final String ATTENDEES = """
			MATCH (ev:Event {tenantId: $tenantId, id: $eventId})
			UNWIND $participants AS p
			MERGE (e:Employee {tenantId: $tenantId, id: p.id})
			MERGE (e)-[r:ATTENDS]->(ev)
			SET r.going = p.going, r.checkedIn = p.checkedIn, r.at = $at
			""";

	private final Driver driver;
	private final GroupMembershipQuery groups;
	private final EventGraphQuery events;

	SocialGraphWriter(Driver driver, GroupMembershipQuery groups, EventGraphQuery events) {
		this.driver = driver; this.groups = groups; this.events = events;
	}

	/** Đọc lại nhóm từ Postgres và thay toàn bộ cạnh MEMBER_OF của nhóm; nhóm đã xoá thì gỡ node. */
	void syncGroup(UUID tenantId, UUID groupId) {
		write(tx -> {
			lock(tx, tenantId);
			boolean active = groups.isActive(tenantId, groupId);
			applyGroup(tx, tenantId, groupId, active, active ? groups.rolesIn(tenantId, groupId) : Map.of(), GraphKeys.nanos(Instant.now()));
		});
	}

	/** Đọc lại sự kiện từ Postgres và thay toàn bộ cạnh ATTENDS/HOSTS; sự kiện không còn thì gỡ node. */
	void syncEvent(UUID tenantId, UUID eventId) {
		write(tx -> {
			lock(tx, tenantId);
			applyEvent(tx, tenantId, eventId, events.state(tenantId, eventId).orElse(null), GraphKeys.nanos(Instant.now()));
		});
	}

	static void applyGroup(TransactionContext tx, UUID tenantId, UUID groupId, boolean active, Map<UUID, String> roles, long at) {
		String tenant = tenantId.toString();
		if (!active) {
			tx.run(DELETE_GROUP, Map.of("tenantId", tenant, "groupId", groupId.toString()));
			return;
		}
		List<String> ids = new ArrayList<>();
		List<Map<String, Object>> members = new ArrayList<>();
		roles.forEach((employee, role) -> { ids.add(employee.toString()); members.add(Map.of("id", employee.toString(), "role", role)); });
		tx.run(ADOPT_EMPLOYEES, Map.of("ids", ids, "tenantId", tenant));
		tx.run(UPSERT_GROUP, Map.of("tenantId", tenant, "groupId", groupId.toString(), "memberIds", ids, "at", at));
		tx.run(MEMBERS, Map.of("tenantId", tenant, "groupId", groupId.toString(), "members", members, "at", at));
		GraphKeys.touchEmployees(tx, tenant, ids, at);
	}

	static void applyEvent(TransactionContext tx, UUID tenantId, UUID eventId, EventGraphQuery.EventGraphState state, long at) {
		String tenant = tenantId.toString();
		if (state == null) {
			tx.run(DELETE_EVENT, Map.of("tenantId", tenant, "eventId", eventId.toString()));
			return;
		}
		List<String> ids = new ArrayList<>();
		List<Map<String, Object>> participants = new ArrayList<>();
		for (EventGraphQuery.Participant p : state.participants()) {
			ids.add(p.employeeId().toString());
			participants.add(Map.of("id", p.employeeId().toString(), "going", p.going(), "checkedIn", p.checkedIn()));
		}
		Map<String, Object> params = new HashMap<>();
		params.put("tenantId", tenant); params.put("eventId", eventId.toString());
		params.put("groupId", state.groupId() == null ? null : state.groupId().toString());
		params.put("audience", state.audience()); params.put("type", state.type()); params.put("status", state.status());
		params.put("participantIds", ids); params.put("at", at);
		tx.run(ADOPT_EMPLOYEES, Map.of("ids", ids, "tenantId", tenant));
		tx.run(UPSERT_EVENT, params);
		tx.run(ATTENDEES, Map.of("tenantId", tenant, "eventId", eventId.toString(), "participants", participants, "at", at));
		GraphKeys.touchEmployees(tx, tenant, ids, at);
	}

	private static void lock(TransactionContext tx, UUID tenantId) {
		tx.run(LOCK, Map.of("lockId", "social:" + tenantId));
	}

	private void write(Consumer<TransactionContext> work) {
		try (Session session = driver.session()) {
			session.executeWriteWithoutResult(work::accept);
		}
		catch (ServiceUnavailableException | SessionExpiredException ex) {
			throw new GraphUnavailableException("Neo4j không khả dụng", ex);
		}
	}
}
