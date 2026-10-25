package vn.crewlink.graph.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.neo4j.driver.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.events.EventCalendarQuery;
import vn.crewlink.graph.GraphUnavailableException;
import vn.crewlink.groups.GroupMembershipQuery;

/**
 * GRP-08 gợi ý nhóm, EVT-09 gợi ý sự kiện và người hay cùng tham dự.
 * <p>
 * "Người quen" của một nhân viên lấy từ đồ thị theo ba nguồn: cùng đơn vị đang hiệu lực ({@code ASSIGNED_TO}), cùng ở một nhóm
 * ({@code MEMBER_OF}) và từng cùng nhận tham dự một sự kiện ({@code ATTENDS}). Mỗi người quen nặng bằng số nguồn nối với mình (1–3).
 * Điểm của một nhóm / sự kiện là tổng trọng số người quen đang ở nhóm / sẽ tham dự sự kiện đó.
 * <p>
 * Neo4j chỉ cho biết "ai nối với ai". Quyền xem và trạng thái lấy từ Postgres (nguồn gốc): nhóm phải còn hoạt động và
 * CÔNG KHAI (không gợi ý nhóm riêng tư để không lộ ai đang ở trong đó), sự kiện phải nằm trong lịch người dùng được xem.
 * Neo4j lỗi thì gợi ý lùi về dữ liệu Postgres (nhóm đông thành viên, sự kiện sắp diễn ra) thay vì báo lỗi.
 */
@Service
class SocialService {
	enum Reason { UNIT, GROUP, EVENT }

	private static final Logger log = LoggerFactory.getLogger(SocialService.class);
	static final int MAX_LIMIT = 20;
	private static final Duration EVENT_HORIZON = Duration.ofDays(30);
	private static final String PEERS_BY_GROUP = """
			MATCH (me:Employee {tenantId: $tenantId, id: $me})-[:MEMBER_OF]->(:Group)<-[:MEMBER_OF]-(p:Employee)
			WHERE p <> me
			RETURN DISTINCT p.id AS id
			""";
	/** Điều động nửa mở [from, to) và chưa huỷ, cùng quy ước với ApproverChainService/ScopeService. */
	private static final String PEERS_BY_UNIT = """
			MATCH (me:Employee {tenantId: $tenantId, id: $me})-[a:ASSIGNED_TO]->(o:OrgUnit)<-[b:ASSIGNED_TO]-(p:Employee)
			WHERE p <> me AND coalesce(a.canceled, false) = false AND coalesce(b.canceled, false) = false
			  AND a.effectiveFrom <= $today AND (a.effectiveTo IS NULL OR a.effectiveTo > $today)
			  AND b.effectiveFrom <= $today AND (b.effectiveTo IS NULL OR b.effectiveTo > $today)
			RETURN DISTINCT p.id AS id
			""";
	private static final String CO_ATTENDEES = """
			MATCH (me:Employee {tenantId: $tenantId, id: $me})-[:ATTENDS]->(ev:Event)<-[:ATTENDS]-(p:Employee)
			WHERE p <> me AND ev.status <> 'CANCELLED'
			RETURN p.id AS id, count(DISTINCT ev) AS shared
			ORDER BY shared DESC, id
			LIMIT $limit
			""";
	private static final String GROUPS_OF_PEERS = """
			MATCH (p:Employee)-[:MEMBER_OF]->(g:Group {tenantId: $tenantId})
			WHERE p.tenantId = $tenantId AND p.id IN $peers
			RETURN g.id AS owner, collect(p.id) AS people
			""";
	private static final String PEERS_GOING = """
			MATCH (p:Employee)-[r:ATTENDS]->(ev:Event {tenantId: $tenantId})
			WHERE ev.id IN $events AND p.tenantId = $tenantId AND p.id IN $peers AND r.going > 0
			RETURN ev.id AS owner, collect(p.id) AS people
			""";
	/** Số người quen dùng để chấm điểm tối đa; đơn vị rất lớn không làm truy vấn phình ra. */
	private static final int MAX_PEERS = 2000;

	private final Neo4jReader neo4j;
	private final GroupMembershipQuery groups;
	private final EventCalendarQuery calendar;
	private final EmployeeQuery employees;

	SocialService(Neo4jReader neo4j, GroupMembershipQuery groups, EventCalendarQuery calendar, EmployeeQuery employees) {
		this.neo4j = neo4j; this.groups = groups; this.calendar = calendar; this.employees = employees;
	}

	/** Điểm một ứng viên: người quen trong đó và nguồn quen biết của họ. */
	record Scored(UUID id, int score, List<UUID> people, Set<Reason> reasons) {}

	List<GroupSuggestion> groupSuggestions(UUID tenantId, UUID me, int limit) {
		Set<UUID> excluded = new HashSet<>(groups.groupIdsOf(tenantId, me));
		excluded.addAll(groups.pendingGroupIdsOf(tenantId, me));
		List<GroupSuggestion> result = new ArrayList<>();
		try {
			Map<UUID, Set<Reason>> peers = knownPeers(tenantId, me);
			List<Scored> scored = score(peers, query(GROUPS_OF_PEERS, tenantId, peers.keySet(), "events", List.of())).stream()
					.filter(s -> !excluded.contains(s.id())).toList();
			Map<UUID, GroupMembershipQuery.GroupSummary> info = groups.summaries(tenantId, scored.stream().map(Scored::id).toList()).stream()
					.collect(Collectors.toMap(GroupMembershipQuery.GroupSummary::id, Function.identity()));
			List<Scored> visible = scored.stream().filter(s -> info.containsKey(s.id()) && "PUBLIC".equals(info.get(s.id()).visibility()))
					.limit(limit).toList();
			Map<UUID, String> names = names(visible.stream().flatMap(s -> s.people().stream().limit(3)).toList());
			for (Scored s : visible) {
				var g = info.get(s.id());
				result.add(new GroupSuggestion(g.id(), g.name(), g.description(), g.type(), g.memberCount(), s.people().size(),
						sample(s.people(), names), s.reasons().stream().map(Enum::name).toList()));
				excluded.add(g.id());
			}
		}
		catch (GraphUnavailableException ex) {
			log.warn("Gợi ý nhóm dùng dữ liệu dự phòng vì Neo4j không khả dụng: {}", ex.getMessage());
		}
		// Chưa đủ (người mới, ít quan hệ) thì bù bằng nhóm công khai đông thành viên.
		if (result.size() < limit) {
			for (var g : groups.popular(tenantId, limit + excluded.size())) {
				if (result.size() >= limit) break;
				if (excluded.add(g.id()))
					result.add(new GroupSuggestion(g.id(), g.name(), g.description(), g.type(), g.memberCount(), 0, List.of(), List.of("POPULAR")));
			}
		}
		return result;
	}

	List<EventSuggestion> eventSuggestions(UUID tenantId, UUID me, int limit) {
		Instant now = Instant.now();
		List<EventCalendarQuery.UpcomingOccurrence> upcoming = calendar.upcomingUnanswered(tenantId, me, now, now.plus(EVENT_HORIZON));
		if (upcoming.isEmpty()) return List.of();
		Map<UUID, Scored> scores = new HashMap<>();
		try {
			Map<UUID, Set<Reason>> peers = knownPeers(tenantId, me);
			List<String> eventIds = upcoming.stream().map(o -> o.eventId().toString()).toList();
			for (Scored s : score(peers, query(PEERS_GOING, tenantId, peers.keySet(), "events", eventIds))) scores.put(s.id(), s);
		}
		catch (GraphUnavailableException ex) {
			log.warn("Gợi ý sự kiện chỉ xếp theo giờ vì Neo4j không khả dụng: {}", ex.getMessage());
		}
		Scored none = new Scored(null, 0, List.of(), Set.of());
		// Nhiều người quen sẽ đi xếp trước; bằng điểm thì buổi sớm hơn trước.
		List<EventCalendarQuery.UpcomingOccurrence> ranked = upcoming.stream()
				.sorted(Comparator.<EventCalendarQuery.UpcomingOccurrence>comparingInt(o -> -scores.getOrDefault(o.eventId(), none).score())
						.thenComparing(EventCalendarQuery.UpcomingOccurrence::startAt))
				.limit(limit).toList();
		Map<UUID, String> names = names(ranked.stream().flatMap(o -> scores.getOrDefault(o.eventId(), none).people().stream().limit(3)).toList());
		List<EventSuggestion> result = new ArrayList<>();
		for (var o : ranked) {
			Scored s = scores.getOrDefault(o.eventId(), none);
			List<String> reasons = s.score() == 0 ? List.of("UPCOMING") : s.reasons().stream().map(Enum::name).toList();
			result.add(new EventSuggestion(o.eventId(), o.occurrenceKey(), o.startAt(), o.endAt(), o.title(), o.type(), o.audience(),
					o.groupName(), o.goingCount(), o.maxAttendees(), s.people().size(), sample(s.people(), names), reasons));
		}
		return result;
	}

	List<CoAttendee> coAttendees(UUID tenantId, UUID me, int limit) {
		Map<UUID, Long> shared = new LinkedHashMap<>();
		try {
			for (Record r : neo4j.read(CO_ATTENDEES, Map.of("tenantId", tenantId.toString(), "me", me.toString(), "limit", limit)))
				shared.put(UUID.fromString(r.get("id").asString()), r.get("shared").asLong());
		}
		catch (GraphUnavailableException ex) {
			log.warn("Không lấy được người cùng tham dự vì Neo4j không khả dụng: {}", ex.getMessage());
			return List.of();
		}
		Map<UUID, String> names = names(shared.keySet());
		return shared.entrySet().stream().filter(e -> names.containsKey(e.getKey()))
				.map(e -> new CoAttendee(e.getKey(), names.get(e.getKey()), e.getValue())).toList();
	}

	// ---------- Tiện ích ----------

	/** Người quen và nguồn quen biết (cùng đơn vị / cùng nhóm / cùng tham dự), tối đa {@value #MAX_PEERS} người. */
	private Map<UUID, Set<Reason>> knownPeers(UUID tenantId, UUID me) {
		Map<String, Object> params = Map.of("tenantId", tenantId.toString(), "me", me.toString(),
				"today", LocalDate.now().toString(), "limit", MAX_PEERS);
		Map<UUID, Set<Reason>> peers = new LinkedHashMap<>();
		collect(peers, neo4j.read(PEERS_BY_UNIT, params), Reason.UNIT);
		collect(peers, neo4j.read(PEERS_BY_GROUP, params), Reason.GROUP);
		collect(peers, neo4j.read(CO_ATTENDEES, params), Reason.EVENT);
		return peers;
	}

	private static void collect(Map<UUID, Set<Reason>> peers, List<Record> rows, Reason reason) {
		for (Record r : rows) {
			if (peers.size() >= MAX_PEERS && !peers.containsKey(UUID.fromString(r.get("id").asString()))) continue;
			peers.computeIfAbsent(UUID.fromString(r.get("id").asString()), k -> EnumSet.noneOf(Reason.class)).add(reason);
		}
	}

	private List<Record> query(String cypher, UUID tenantId, Set<UUID> peers, String listName, List<String> list) {
		if (peers.isEmpty()) return List.of();
		return neo4j.read(cypher, Map.of("tenantId", tenantId.toString(), "peers", peers.stream().map(UUID::toString).toList(), listName, list));
	}

	/** Chấm điểm từng nhóm/sự kiện từ các dòng {@code owner, people}; xếp điểm giảm dần, rồi số người quen, rồi id cho ổn định. */
	static List<Scored> score(Map<UUID, Set<Reason>> peers, List<Record> rows) {
		List<Scored> result = new ArrayList<>();
		for (Record r : rows) {
			List<UUID> people = r.get("people").asList(v -> UUID.fromString(v.asString())).stream().distinct()
					.sorted(Comparator.comparingInt((UUID p) -> -peers.getOrDefault(p, Set.of()).size()).thenComparing(Comparator.naturalOrder()))
					.toList();
			Set<Reason> reasons = EnumSet.noneOf(Reason.class);
			int score = 0;
			for (UUID p : people) {
				Set<Reason> via = peers.getOrDefault(p, Set.of());
				score += via.size();
				reasons.addAll(via);
			}
			if (score > 0) result.add(new Scored(UUID.fromString(r.get("owner").asString()), score, people, reasons));
		}
		result.sort(Comparator.comparingInt((Scored s) -> -s.score()).thenComparingInt(s -> -s.people().size()).thenComparing(Scored::id));
		return result;
	}

	/** Tên nhân viên còn làm việc; người đã nghỉ không hiện tên. */
	private Map<UUID, String> names(java.util.Collection<UUID> ids) {
		if (ids.isEmpty()) return Map.of();
		return employees.summaries(List.copyOf(new HashSet<>(ids))).stream().filter(e -> "ACTIVE".equals(e.status()))
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, EmployeeQuery.Summary::fullName, (a, b) -> a));
	}

	private static List<String> sample(List<UUID> people, Map<UUID, String> names) {
		return people.stream().limit(3).map(names::get).filter(java.util.Objects::nonNull).toList();
	}
}
