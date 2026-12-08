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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.events.EventCalendarQuery;
import vn.crewlink.groups.GroupMembershipQuery;

/**
 * GRP-08 gợi ý nhóm, EVT-09 gợi ý sự kiện và người hay cùng tham dự.
 * <p>
 * "Người quen" của một nhân viên lấy từ đồ thị theo ba nguồn: cùng đơn vị đang hiệu lực ({@code ASSIGNED_TO}), cùng ở một nhóm
 * ({@code MEMBER_OF}) và từng cùng nhận tham dự một sự kiện ({@code ATTENDS}). Mỗi người quen nặng bằng số nguồn nối với mình (1–3).
 * Điểm của một nhóm / sự kiện là tổng trọng số người quen đang ở nhóm / sẽ tham dự sự kiện đó.
 * <p>
 * Quan hệ đọc thẳng từ bảng điều động, nhóm và RSVP ở Postgres. Nhóm phải còn hoạt động và CÔNG KHAI (không gợi ý nhóm riêng tư
 * để không lộ ai đang ở trong đó), sự kiện phải nằm trong lịch người dùng được xem. Người mới ít quan hệ được bù bằng nhóm đông
 * thành viên và sự kiện sắp diễn ra.
 */
@Service
class SocialService {
	enum Reason { UNIT, GROUP, EVENT }

	private static final Logger log = LoggerFactory.getLogger(SocialService.class);
	static final int MAX_LIMIT = 20;
	private static final Duration EVENT_HORIZON = Duration.ofDays(30);
	private static final String PEERS_BY_GROUP = """
			SELECT DISTINCT gm2.employee_id AS id
			  FROM group_members gm1
			  JOIN employee_groups g ON g.id = gm1.group_id AND g.deleted_at IS NULL
			  JOIN group_members gm2 ON gm2.group_id = gm1.group_id AND gm2.employee_id <> gm1.employee_id
			 WHERE gm1.tenant_id = :tenantId AND gm1.employee_id = :me
			""";
	/** Điều động nửa mở [from, to) và chưa huỷ, cùng quy ước với ApproverChainService/ScopeService. */
	private static final String PEERS_BY_UNIT = """
			SELECT DISTINCT b.employee_id AS id
			  FROM employee_assignments a
			  JOIN employees me ON me.id = a.employee_id AND me.tenant_id = :tenantId
			  JOIN employee_assignments b ON b.org_unit_id = a.org_unit_id AND b.employee_id <> a.employee_id AND b.status = 'ACTIVE'
			 WHERE a.employee_id = :me AND a.status = 'ACTIVE'
			   AND a.effective_from <= :today AND (a.effective_to IS NULL OR a.effective_to > :today)
			   AND b.effective_from <= :today AND (b.effective_to IS NULL OR b.effective_to > :today)
			""";
	/** Người có ít nhất một buổi nhận tham dự hoặc có mặt ("Có thể" và "Không tham dự" không tạo quan hệ). */
	private static final String PARTICIPANTS = """
			participants AS (
			    SELECT r.event_id, r.employee_id, count(*) FILTER (WHERE r.status = 'GOING') AS going
			      FROM event_rsvps r JOIN calendar_events ev ON ev.id = r.event_id AND ev.status <> 'CANCELLED'
			     WHERE r.tenant_id = :tenantId
			     GROUP BY r.event_id, r.employee_id
			    HAVING count(*) FILTER (WHERE r.status = 'GOING' OR r.checked_in) > 0
			)
			""";
	private static final String CO_ATTENDEES = "WITH " + PARTICIPANTS + """
			SELECT p.employee_id AS id, count(DISTINCT p.event_id) AS shared
			  FROM participants m JOIN participants p ON p.event_id = m.event_id AND p.employee_id <> m.employee_id
			 WHERE m.employee_id = :me
			 GROUP BY p.employee_id ORDER BY shared DESC, p.employee_id LIMIT :limit
			""";
	private static final String GROUPS_OF_PEERS = """
			SELECT gm.group_id AS owner, array_agg(gm.employee_id::text) AS people
			  FROM group_members gm JOIN employee_groups g ON g.id = gm.group_id AND g.deleted_at IS NULL
			 WHERE gm.tenant_id = :tenantId AND gm.employee_id IN (:peers)
			 GROUP BY gm.group_id
			""";
	private static final String PEERS_GOING = "WITH " + PARTICIPANTS + """
			SELECT p.event_id AS owner, array_agg(p.employee_id::text) AS people
			  FROM participants p WHERE p.going > 0 AND p.event_id IN (:events) AND p.employee_id IN (:peers)
			 GROUP BY p.event_id
			""";
	/** Số người quen dùng để chấm điểm tối đa; đơn vị rất lớn không làm truy vấn phình ra. */
	private static final int MAX_PEERS = 2000;

	private final JdbcClient jdbc;
	private final GroupMembershipQuery groups;
	private final EventCalendarQuery calendar;
	private final EmployeeQuery employees;

	SocialService(JdbcClient jdbc, GroupMembershipQuery groups, EventCalendarQuery calendar, EmployeeQuery employees) {
		this.jdbc = jdbc; this.groups = groups; this.calendar = calendar; this.employees = employees;
	}

	/** Điểm một ứng viên: người quen trong đó và nguồn quen biết của họ. */
	record Scored(UUID id, int score, List<UUID> people, Set<Reason> reasons) {}

	List<GroupSuggestion> groupSuggestions(UUID tenantId, UUID me, int limit) {
		Set<UUID> excluded = new HashSet<>(groups.groupIdsOf(tenantId, me));
		excluded.addAll(groups.pendingGroupIdsOf(tenantId, me));
		List<GroupSuggestion> result = new ArrayList<>();
		{
			Map<UUID, Set<Reason>> peers = knownPeers(tenantId, me);
			List<Scored> scored = score(peers, ownerRows(GROUPS_OF_PEERS, tenantId, peers.keySet(), null)).stream()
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
		{
			Map<UUID, Set<Reason>> peers = knownPeers(tenantId, me);
			List<UUID> eventIds = upcoming.stream().map(EventCalendarQuery.UpcomingOccurrence::eventId).distinct().toList();
			for (Scored s : score(peers, ownerRows(PEERS_GOING, tenantId, peers.keySet(), eventIds))) scores.put(s.id(), s);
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
		jdbc.sql(CO_ATTENDEES).param("tenantId", tenantId).param("me", me).param("limit", limit)
				.query((rs, i) -> shared.put(rs.getObject("id", UUID.class), rs.getLong("shared"))).list();
		Map<UUID, String> names = names(shared.keySet());
		return shared.entrySet().stream().filter(e -> names.containsKey(e.getKey()))
				.map(e -> new CoAttendee(e.getKey(), names.get(e.getKey()), e.getValue())).toList();
	}

	// ---------- Tiện ích ----------

	/** Người quen và nguồn quen biết (cùng đơn vị / cùng nhóm / cùng tham dự), tối đa {@value #MAX_PEERS} người. */
	private Map<UUID, Set<Reason>> knownPeers(UUID tenantId, UUID me) {
		Map<UUID, Set<Reason>> peers = new LinkedHashMap<>();
		collect(peers, ids(PEERS_BY_UNIT, tenantId, me, true), Reason.UNIT);
		collect(peers, ids(PEERS_BY_GROUP, tenantId, me, false), Reason.GROUP);
		collect(peers, jdbc.sql(CO_ATTENDEES).param("tenantId", tenantId).param("me", me).param("limit", MAX_PEERS)
				.query((rs, i) -> rs.getObject("id", UUID.class)).list(), Reason.EVENT);
		return peers;
	}

	private List<UUID> ids(String sql, UUID tenantId, UUID me, boolean today) {
		var spec = jdbc.sql(sql).param("tenantId", tenantId).param("me", me);
		if (today) spec = spec.param("today", java.sql.Date.valueOf(LocalDate.now()));
		return spec.query((rs, i) -> rs.getObject("id", UUID.class)).list();
	}

	private static void collect(Map<UUID, Set<Reason>> peers, List<UUID> ids, Reason reason) {
		for (UUID id : ids) {
			if (peers.size() >= MAX_PEERS && !peers.containsKey(id)) continue;
			peers.computeIfAbsent(id, k -> EnumSet.noneOf(Reason.class)).add(reason);
		}
	}

	/** Một dòng chủ sở hữu (nhóm/sự kiện) và người quen đang ở đó. */
	record OwnerRow(UUID owner, List<UUID> people) {}

	private List<OwnerRow> ownerRows(String sql, UUID tenantId, Set<UUID> peers, List<UUID> events) {
		if (peers.isEmpty() || (events != null && events.isEmpty())) return List.of();
		var spec = jdbc.sql(sql).param("tenantId", tenantId).param("peers", List.copyOf(peers));
		if (events != null) spec = spec.param("events", events);
		return spec.query((rs, i) -> new OwnerRow(rs.getObject("owner", UUID.class),
				java.util.Arrays.stream((String[]) rs.getArray("people").getArray()).map(UUID::fromString).toList())).list();
	}

	/** Chấm điểm từng nhóm/sự kiện từ các dòng {@code owner, people}; xếp điểm giảm dần, rồi số người quen, rồi id cho ổn định. */
	static List<Scored> score(Map<UUID, Set<Reason>> peers, List<OwnerRow> rows) {
		List<Scored> result = new ArrayList<>();
		for (OwnerRow r : rows) {
			List<UUID> people = r.people().stream().distinct()
					.sorted(Comparator.comparingInt((UUID p) -> -peers.getOrDefault(p, Set.of()).size()).thenComparing(Comparator.naturalOrder()))
					.toList();
			Set<Reason> reasons = EnumSet.noneOf(Reason.class);
			int score = 0;
			for (UUID p : people) {
				Set<Reason> via = peers.getOrDefault(p, Set.of());
				score += via.size();
				reasons.addAll(via);
			}
			if (score > 0) result.add(new Scored(r.owner(), score, people, reasons));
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
