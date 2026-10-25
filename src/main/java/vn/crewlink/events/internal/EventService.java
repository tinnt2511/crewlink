package vn.crewlink.events.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.events.CalendarEventChanged;
import vn.crewlink.events.EventPermissions;
import vn.crewlink.groups.GroupMembershipQuery;
import vn.crewlink.iam.UserDirectory;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.NotificationCommand;
import vn.crewlink.platform.NotificationService;

@Service
class EventService {
	private static final Set<String> TYPES = Set.of("MEETING", "ACTIVITY", "TRAINING");
	private static final Set<String> AUDIENCES = Set.of("GROUP", "INVITED", "COMPANY");
	private static final Set<String> RSVP_STATUSES = Set.of("GOING", "MAYBE", "DECLINED");
	private static final Set<String> REMINDED = Set.of("GOING", "MAYBE");
	private static final String AUDIT_TYPE = "CALENDAR_EVENT";
	/** Buổi bị dời có thể nằm ngoài khoảng truy vấn theo giờ gốc; quét rộng thêm rồi lọc theo giờ thật. */
	private static final Duration PAD = Duration.ofDays(7);
	private static final Duration MAX_LENGTH = Duration.ofDays(31);
	private static final Duration MAX_RANGE = Duration.ofDays(92);
	private static final Duration REMINDER_WINDOW = Duration.ofMinutes(10);
	private static final int MAX_REMINDER_MINUTES = 7 * 24 * 60;
	/** Không bao giờ trùng id thật: thay cho danh sách nhóm rỗng trong câu IN. */
	private static final UUID NO_GROUP = new UUID(0, 0);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");

	private final CalendarEventRepository events;
	private final EventInviteeRepository invitees;
	private final EventRsvpRepository rsvps;
	private final EventOverrideRepository overrides;
	private final EventAccess access;
	private final GroupMembershipQuery groups;
	private final EmployeeQuery employees;
	private final UserDirectory users;
	private final NotificationService notifications;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final ApplicationEventPublisher publisher;

	EventService(CalendarEventRepository events, EventInviteeRepository invitees, EventRsvpRepository rsvps,
			EventOverrideRepository overrides, EventAccess access, GroupMembershipQuery groups, EmployeeQuery employees,
			UserDirectory users, NotificationService notifications, AuditTrail audit, JdbcTemplate jdbc, ApplicationEventPublisher publisher) {
		this.events = events; this.invitees = invitees; this.rsvps = rsvps; this.overrides = overrides; this.access = access;
		this.groups = groups; this.employees = employees; this.users = users; this.notifications = notifications;
		this.audit = audit; this.jdbc = jdbc; this.publisher = publisher;
	}

	/** Một buổi cụ thể: {@code key} là giờ bắt đầu gốc, {@code start}/{@code end} là giờ thật sau khi dời. */
	private record Slot(CalendarEvent event, Instant key, Instant start, Instant end, boolean moved) {}

	// ---------- Tạo, sửa, huỷ ----------

	@Transactional
	EventView create(UUID tenantId, EventRequest input) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		String audience = input.audience();
		if (!AUDIENCES.contains(audience)) throw new IllegalArgumentException("Đối tượng sự kiện không hợp lệ");
		if ("COMPANY".equals(audience)) {
			if (input.groupId() != null) throw new IllegalArgumentException("Sự kiện toàn công ty không thuộc nhóm nào");
			if (!access.companyManager(tenantId)) throw new AccessDeniedException("Cần quyền quản lý sự kiện toàn công ty");
		} else {
			if (input.groupId() == null) throw new IllegalArgumentException("Chọn nhóm tổ chức sự kiện");
			if (!groups.isActive(tenantId, input.groupId())) throw new NoSuchElementException("Không tìm thấy nhóm");
			if (!groups.canManage(tenantId, input.groupId(), me))
				throw new AccessDeniedException("Chỉ chủ nhóm hoặc quản trị nhóm được tạo sự kiện của nhóm");
		}
		Recurrence recurrence = validate(tenantId, input, true);
		CalendarEvent event = new CalendarEvent(tenantId, input.groupId(), audience, me);
		apply(event, input, recurrence);
		events.save(event);
		List<UUID> invited = saveInvitees(event, input.inviteeIds());
		audit.record(tenantId, AUDIT_TYPE, event.getId(), AuditActions.CREATED, Set.of("title", "startAt", "endAt", "audience"));
		changed(event);
		Collection<UUID> recipients = switch (audience) {
			case "GROUP" -> groups.memberIds(tenantId, event.getGroupId());
			case "INVITED" -> invited;
			default -> List.of(); // toàn công ty: không gửi hàng loạt, nhân viên thấy trên lịch
		};
		notifyEmployees(tenantId, without(recipients, me), "EVENT_CREATED",
				Map.of("title", event.getTitle(), "time", format(event.getStartAt(), access.zone(tenantId))),
				"event:created:" + event.getId() + ":");
		return view(event, me);
	}

	@Transactional
	EventView update(UUID tenantId, UUID eventId, EventRequest input) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireManage(event, me);
		requireScheduled(event);
		boolean startChanged = !event.getStartAt().equals(input.startAt());
		Recurrence recurrence = validate(tenantId, input, startChanged);
		String newRule = recurrence == null ? null : recurrence.toRule();
		boolean timingChanged = startChanged || !event.getEndAt().equals(input.endAt()) || !Objects.equals(event.getRecurrenceRule(), newRule);
		apply(event, input, recurrence);
		if (timingChanged) {
			// Giờ gốc của các buổi đã đổi: ngoại lệ và trả lời cũ không còn khớp buổi nào.
			overrides.deleteByEventId(eventId);
			rsvps.deleteByEventIdAndOccurrenceKeyGreaterThanEqual(eventId, Instant.now());
		}
		if ("INVITED".equals(event.getAudience())) {
			invitees.deleteByEventId(eventId);
			invitees.flush(); // xoá trước khi chèn lại, tránh đụng unique (event_id, employee_id)
			saveInvitees(event, input.inviteeIds());
		}
		audit.record(tenantId, AUDIT_TYPE, eventId, AuditActions.UPDATED, Set.of("title", "startAt", "endAt", "recurrenceRule"));
		changed(event);
		return view(event, me);
	}

	@Transactional
	void cancel(UUID tenantId, UUID eventId) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireManage(event, me);
		requireScheduled(event);
		event.cancel();
		Set<UUID> recipients = rsvps.findByEventIdAndOccurrenceKeyGreaterThanEqual(eventId, Instant.now()).stream()
				.filter(r -> REMINDED.contains(r.getStatus())).map(EventRsvp::getEmployeeId).collect(Collectors.toSet());
		String when = event.isRecurring() ? "tất cả các buổi" : format(event.getStartAt(), access.zone(tenantId));
		notifyEmployees(tenantId, without(recipients, me), "EVENT_CANCELLED", Map.of("title", event.getTitle(), "time", when),
				"event:cancelled:" + eventId + ":all:");
		audit.record(tenantId, AUDIT_TYPE, eventId, AuditActions.CANCELED, Set.of("status"));
		changed(event);
	}

	/** Huỷ hoặc dời riêng một buổi của chuỗi lặp. */
	@Transactional
	void changeOccurrence(UUID tenantId, UUID eventId, OccurrenceChangeRequest input) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireManage(event, me);
		requireScheduled(event);
		if (!event.isRecurring()) throw new IllegalArgumentException("Sự kiện không lặp: hãy sửa trực tiếp sự kiện");
		Slot slot = slot(event, input.originalStart());
		EventOverride override = overrides.findByEventIdAndOriginalStart(eventId, slot.key())
				.orElseGet(() -> new EventOverride(tenantId, eventId, slot.key()));
		ZoneId zone = access.zone(tenantId);
		String template;
		String when;
		if (input.cancelled()) {
			override.cancelOccurrence();
			template = "EVENT_CANCELLED";
			when = format(slot.start(), zone);
		} else {
			if (input.newStart() == null || input.newEnd() == null || !input.newEnd().isAfter(input.newStart())
					|| Duration.between(input.newStart(), input.newEnd()).compareTo(MAX_LENGTH) > 0)
				throw new IllegalArgumentException("Giờ mới của buổi không hợp lệ");
			override.move(input.newStart(), input.newEnd());
			template = "EVENT_RESCHEDULED";
			when = format(input.newStart(), zone);
		}
		overrides.save(override);
		Set<UUID> recipients = rsvps.findByEventIdAndOccurrenceKeyOrderByCreatedAt(eventId, slot.key()).stream()
				.filter(r -> REMINDED.contains(r.getStatus())).map(EventRsvp::getEmployeeId).collect(Collectors.toSet());
		notifyEmployees(tenantId, without(recipients, me), template, Map.of("title", event.getTitle(), "time", when),
				"event:" + template.toLowerCase() + ":" + eventId + ":" + slot.key().toEpochMilli() + ":" + when + ":");
		audit.record(tenantId, AUDIT_TYPE, eventId, AuditActions.UPDATED, Set.of("occurrence"));
	}

	// ---------- Xem ----------

	@Transactional(readOnly = true)
	EventView get(UUID tenantId, UUID eventId) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireVisible(event, me);
		return view(event, me);
	}

	@Transactional(readOnly = true)
	List<OccurrenceView> myCalendar(UUID tenantId, Instant from, Instant to) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		validateRange(from, to);
		return calendarFor(tenantId, me, from, to);
	}

	@Transactional(readOnly = true)
	List<OccurrenceView> groupCalendar(UUID tenantId, UUID groupId, Instant from, Instant to) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		validateRange(from, to);
		if (groups.roleOf(tenantId, groupId, me).isEmpty())
			throw new AccessDeniedException("Chỉ thành viên nhóm xem được lịch của nhóm");
		return occurrences(tenantId, me, events.findGroupCandidates(tenantId, groupId, from.minus(PAD), to.plus(PAD)),
				Set.of(groupId), from, to);
	}

	@Transactional(readOnly = true)
	List<AttendeeView> attendees(UUID tenantId, UUID eventId, Instant occurrenceKey) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireVisible(event, me);
		Slot slot = slot(event, occurrenceKey);
		List<EventRsvp> rows = rsvps.findByEventIdAndOccurrenceKeyOrderByCreatedAt(eventId, slot.key());
		Map<UUID, EmployeeQuery.Summary> people = employees.summaries(rows.stream().map(EventRsvp::getEmployeeId).toList()).stream()
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, e -> e, (a, b) -> a));
		return rows.stream().map(r -> {
			EmployeeQuery.Summary e = people.get(r.getEmployeeId());
			return new AttendeeView(r.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(), r.getStatus(), r.isCheckedIn());
		}).toList();
	}

	// ---------- Tham dự và điểm danh ----------

	@Transactional
	RsvpResult rsvp(UUID tenantId, UUID eventId, RsvpRequest input) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireScheduled(event);
		if (!canSee(event, me)) throw new AccessDeniedException("Bạn không thuộc đối tượng của sự kiện này");
		if (!RSVP_STATUSES.contains(input.status())) throw new IllegalArgumentException("Trạng thái tham dự không hợp lệ");
		Slot slot = slot(event, input.occurrenceKey());
		if (!slot.end().isAfter(Instant.now())) throw new BusinessConflictException("Buổi này đã kết thúc");
		lock(eventId, slot.key());
		if ("GOING".equals(input.status()) && event.getMaxAttendees() != null
				&& rsvps.countByEventIdAndOccurrenceKeyAndStatusAndEmployeeIdNot(eventId, slot.key(), "GOING", me) >= event.getMaxAttendees())
			throw new BusinessConflictException("Buổi này đã đủ " + event.getMaxAttendees() + " người tham dự");
		EventRsvp row = rsvps.findByEventIdAndOccurrenceKeyAndEmployeeId(eventId, slot.key(), me)
				.orElseGet(() -> new EventRsvp(tenantId, eventId, slot.key(), me, input.status()));
		row.respond(input.status());
		rsvps.save(row);
		changed(event);
		List<OccurrenceView> conflicts = !"GOING".equals(input.status()) ? List.of()
				: calendarFor(tenantId, me, slot.start(), slot.end()).stream()
						.filter(o -> "GOING".equals(o.myRsvp()) && !(o.eventId().equals(eventId) && o.occurrenceKey().equals(slot.key())))
						.toList();
		return new RsvpResult(row.getStatus(), conflicts);
	}

	@Transactional
	AttendeeView markAttendance(UUID tenantId, UUID eventId, AttendanceRequest input) {
		UUID me = access.ownEmployee(EventPermissions.EVENT_READ, tenantId);
		CalendarEvent event = requireEvent(tenantId, eventId);
		requireManage(event, me);
		Slot slot = slot(event, input.occurrenceKey());
		Instant now = Instant.now();
		if (slot.start().isAfter(now.plus(Duration.ofMinutes(30))))
			throw new BusinessConflictException("Chỉ điểm danh được từ 30 phút trước giờ bắt đầu");
		var employee = employees.summary(input.employeeId());
		if (!employee.tenantId().equals(tenantId)) throw new NoSuchElementException("Không tìm thấy nhân viên trong công ty");
		var existing = rsvps.findByEventIdAndOccurrenceKeyAndEmployeeId(eventId, slot.key(), input.employeeId());
		// Người có mặt mà chưa trả lời trước vẫn điểm danh được (ghi nhận là Tham dự), nhưng phải thuộc đối tượng của sự kiện.
		if (existing.isEmpty() && !canSee(event, input.employeeId()))
			throw new IllegalArgumentException("Người này không thuộc đối tượng của sự kiện");
		EventRsvp row = existing.orElseGet(() -> new EventRsvp(tenantId, eventId, slot.key(), input.employeeId(), "GOING"));
		row.markPresent(input.present(), now);
		rsvps.save(row);
		changed(event);
		return new AttendeeView(row.getEmployeeId(), employee.code(), employee.fullName(), row.getStatus(), row.isCheckedIn());
	}

	// ---------- Phản ứng với module nhóm và nhắc lịch ----------

	@Transactional
	void cancelGroupEvents(UUID tenantId, UUID groupId) {
		events.findByTenantIdAndGroupIdAndStatus(tenantId, groupId, "SCHEDULED").forEach(event -> { event.cancel(); changed(event); });
	}

	@Transactional
	void removeFutureParticipation(UUID tenantId, UUID groupId, UUID employeeId, Instant from) {
		List<UUID> ids = events.findByTenantIdAndGroupIdAndStatus(tenantId, groupId, "SCHEDULED").stream().map(CalendarEvent::getId).toList();
		if (ids.isEmpty()) return;
		rsvps.deleteByEventIdInAndEmployeeIdAndOccurrenceKeyGreaterThanEqual(ids, employeeId, from);
		invitees.deleteByEventIdInAndEmployeeId(ids, employeeId);
		ids.forEach(id -> publisher.publishEvent(new CalendarEventChanged(tenantId, id, Instant.now())));
	}

	/** Gửi nhắc cho buổi có giờ nhắc nằm trong (now - 10 phút, now]; trả về số thông báo đã gửi đi. */
	@Transactional
	int sendDueReminders(Instant now) {
		List<CalendarEvent> list = events.findReminderCandidates(now, now.plus(Duration.ofMinutes(MAX_REMINDER_MINUTES)).plus(PAD));
		if (list.isEmpty()) return 0;
		List<UUID> ids = list.stream().map(CalendarEvent::getId).toList();
		Map<UUID, Map<Instant, EventOverride>> overridesById = overridesByEvent(ids);
		Map<String, List<EventRsvp>> answers = rsvps.findByEventIdInAndOccurrenceKeyBetween(ids, now.minus(PAD),
				now.plus(Duration.ofMinutes(MAX_REMINDER_MINUTES)).plus(PAD)).stream().collect(Collectors.groupingBy(r -> r.getEventId() + "|" + r.getOccurrenceKey()));
		Map<UUID, ZoneId> zones = new HashMap<>();
		int sent = 0;
		for (CalendarEvent event : list) {
			ZoneId zone = zones.computeIfAbsent(event.getTenantId(), access::zone);
			Duration lead = Duration.ofMinutes(event.getReminderMinutes());
			for (Slot slot : slots(event, overridesById, zone, now, now.plus(lead).plus(REMINDER_WINDOW))) {
				Instant remindAt = slot.start().minus(lead);
				if (remindAt.isAfter(now) || !remindAt.isAfter(now.minus(REMINDER_WINDOW))) continue;
				List<UUID> recipients = answers.getOrDefault(event.getId() + "|" + slot.key(), List.of()).stream()
						.filter(r -> REMINDED.contains(r.getStatus())).map(EventRsvp::getEmployeeId).toList();
				sent += notifyEmployees(event.getTenantId(), recipients, "EVENT_REMINDER",
						Map.of("title", event.getTitle(), "time", format(slot.start(), zone), "minutes", String.valueOf(event.getReminderMinutes())),
						"event:reminder:" + event.getId() + ":" + slot.key().toEpochMilli() + ":");
			}
		}
		return sent;
	}

	// ---------- Tính buổi và quyền ----------

	/** Lịch của một nhân viên trong [from, to), dùng chung cho trang lịch và {@link EventCalendarQueryAdapter}. */
	List<OccurrenceView> calendarFor(UUID tenantId, UUID me, Instant from, Instant to) {
		Set<UUID> myGroups = groups.groupIdsOf(tenantId, me);
		List<CalendarEvent> list = events.findCandidates(tenantId, myGroups.isEmpty() ? List.of(NO_GROUP) : myGroups,
				from.minus(PAD), to.plus(PAD));
		return occurrences(tenantId, me, list, myGroups, from, to);
	}

	private List<OccurrenceView> occurrences(UUID tenantId, UUID me, List<CalendarEvent> list, Set<UUID> myGroups, Instant from, Instant to) {
		if (list.isEmpty()) return List.of();
		ZoneId zone = access.zone(tenantId);
		List<UUID> ids = list.stream().map(CalendarEvent::getId).toList();
		Map<UUID, Map<Instant, EventOverride>> overridesById = overridesByEvent(ids);
		Set<UUID> invitedTo = invitees.findByEventIdIn(ids).stream().filter(i -> i.getEmployeeId().equals(me))
				.map(EventInvitee::getEventId).collect(Collectors.toSet());
		Map<String, List<EventRsvp>> answers = rsvps.findByEventIdInAndOccurrenceKeyBetween(ids, from.minus(PAD), to.plus(PAD))
				.stream().collect(Collectors.groupingBy(r -> r.getEventId() + "|" + r.getOccurrenceKey()));
		Map<UUID, String> groupNames = groups.names(tenantId, list.stream().map(CalendarEvent::getGroupId)
				.filter(Objects::nonNull).collect(Collectors.toSet()));
		boolean companyManager = access.companyManager(tenantId);
		Map<UUID, Boolean> managedGroups = new HashMap<>();
		List<OccurrenceView> result = new ArrayList<>();
		for (CalendarEvent event : list) {
			boolean manage = event.getGroupId() == null ? me.equals(event.getCreatedBy()) || companyManager
					: managedGroups.computeIfAbsent(event.getGroupId(), g -> groups.canManage(tenantId, g, me));
			boolean visible = switch (event.getAudience()) {
				case "COMPANY" -> true;
				case "GROUP" -> myGroups.contains(event.getGroupId());
				default -> manage || me.equals(event.getCreatedBy()) || invitedTo.contains(event.getId());
			};
			if (!visible) continue;
			for (Slot slot : slots(event, overridesById, zone, from, to)) {
				List<EventRsvp> rows = answers.getOrDefault(event.getId() + "|" + slot.key(), List.of());
				EventRsvp mine = rows.stream().filter(r -> r.getEmployeeId().equals(me)).findFirst().orElse(null);
				long going = rows.stream().filter(r -> "GOING".equals(r.getStatus())).count();
				result.add(new OccurrenceView(event.getId(), slot.key(), slot.start(), slot.end(), event.getTitle(), event.getType(),
						event.getAudience(), event.getGroupId(), groupNames.get(event.getGroupId()), event.getLocation(),
						event.getOnlineLink(), event.isRecurring(), slot.moved(), mine == null ? null : mine.getStatus(),
						mine != null && mine.isCheckedIn(), going, event.getMaxAttendees(), manage));
			}
		}
		result.sort(Comparator.comparing(OccurrenceView::startAt));
		return result;
	}

	private List<Slot> slots(CalendarEvent event, Map<UUID, Map<Instant, EventOverride>> overridesById, ZoneId zone, Instant from, Instant to) {
		Duration length = Duration.between(event.getStartAt(), event.getEndAt());
		Recurrence recurrence = Recurrence.parse(event.getRecurrenceRule());
		Instant scanFrom = from.minus(PAD);
		Instant scanTo = to.plus(PAD);
		List<Instant> keys = recurrence == null
				? (event.getStartAt().isBefore(scanTo) && event.getEndAt().isAfter(scanFrom) ? List.of(event.getStartAt()) : List.of())
				: recurrence.starts(event.getStartAt(), length, zone, scanFrom, scanTo);
		Map<Instant, EventOverride> own = overridesById.getOrDefault(event.getId(), Map.of());
		List<Slot> result = new ArrayList<>();
		for (Instant key : keys) {
			EventOverride override = own.get(key);
			if (override != null && override.isCancelled()) continue;
			Instant start = override != null && override.getNewStart() != null ? override.getNewStart() : key;
			Instant end = override != null && override.getNewEnd() != null ? override.getNewEnd() : key.plus(length);
			if (start.isBefore(to) && end.isAfter(from)) result.add(new Slot(event, key, start, end, override != null));
		}
		return result;
	}

	/** Buổi có giờ gốc đúng bằng {@code key}; 404 nếu không có buổi đó, 409 nếu buổi đã bị huỷ riêng. */
	private Slot slot(CalendarEvent event, Instant key) {
		if (key == null) throw new IllegalArgumentException("Thiếu buổi cần thao tác");
		Duration length = Duration.between(event.getStartAt(), event.getEndAt());
		Recurrence recurrence = Recurrence.parse(event.getRecurrenceRule());
		boolean exists = recurrence == null ? key.equals(event.getStartAt())
				: recurrence.starts(event.getStartAt(), length, access.zone(event.getTenantId()), key, key.plusNanos(1)).contains(key);
		if (!exists) throw new NoSuchElementException("Không tìm thấy buổi này của sự kiện");
		EventOverride override = overrides.findByEventIdAndOriginalStart(event.getId(), key).orElse(null);
		if (override != null && override.isCancelled()) throw new BusinessConflictException("Buổi này đã bị huỷ");
		Instant start = override != null && override.getNewStart() != null ? override.getNewStart() : key;
		Instant end = override != null && override.getNewEnd() != null ? override.getNewEnd() : key.plus(length);
		return new Slot(event, key, start, end, override != null);
	}

	private Map<UUID, Map<Instant, EventOverride>> overridesByEvent(Collection<UUID> ids) {
		Map<UUID, Map<Instant, EventOverride>> result = new HashMap<>();
		for (EventOverride o : overrides.findByEventIdIn(ids))
			result.computeIfAbsent(o.getEventId(), k -> new HashMap<>()).put(o.getOriginalStart(), o);
		return result;
	}

	private boolean canSee(CalendarEvent event, UUID me) {
		return switch (event.getAudience()) {
			case "COMPANY" -> true;
			case "GROUP" -> groups.roleOf(event.getTenantId(), event.getGroupId(), me).isPresent();
			default -> me.equals(event.getCreatedBy()) || invitees.existsByEventIdAndEmployeeId(event.getId(), me)
					|| groups.canManage(event.getTenantId(), event.getGroupId(), me);
		};
	}

	private boolean canManage(CalendarEvent event, UUID me) {
		return event.getGroupId() == null ? me.equals(event.getCreatedBy()) || access.companyManager(event.getTenantId())
				: groups.canManage(event.getTenantId(), event.getGroupId(), me);
	}

	private void requireVisible(CalendarEvent event, UUID me) {
		if (!canSee(event, me) && !canManage(event, me)) throw new AccessDeniedException("Bạn không xem được sự kiện này");
	}

	private void requireManage(CalendarEvent event, UUID me) {
		if (!canManage(event, me)) throw new AccessDeniedException("Chỉ người quản lý sự kiện được thao tác");
	}

	private void requireScheduled(CalendarEvent event) {
		if (!event.isScheduled()) throw new BusinessConflictException("Sự kiện đã bị huỷ");
	}

	private CalendarEvent requireEvent(UUID tenantId, UUID eventId) {
		return events.findByIdAndTenantId(eventId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy sự kiện"));
	}

	// ---------- Kiểm tra dữ liệu ----------

	private Recurrence validate(UUID tenantId, EventRequest input, boolean checkPast) {
		if (!TYPES.contains(input.type())) throw new IllegalArgumentException("Loại sự kiện không hợp lệ");
		if (input.title().isBlank()) throw new IllegalArgumentException("Tiêu đề không được để trống");
		if (!input.endAt().isAfter(input.startAt())) throw new IllegalArgumentException("Giờ kết thúc phải sau giờ bắt đầu");
		if (Duration.between(input.startAt(), input.endAt()).compareTo(MAX_LENGTH) > 0)
			throw new IllegalArgumentException("Một buổi không dài quá 31 ngày");
		if (checkPast && input.startAt().isBefore(Instant.now().minus(Duration.ofMinutes(5))))
			throw new IllegalArgumentException("Không tạo sự kiện trong quá khứ");
		if (input.maxAttendees() != null && (input.maxAttendees() < 1 || input.maxAttendees() > 10_000))
			throw new IllegalArgumentException("Giới hạn người tham dự phải từ 1 đến 10.000");
		if (input.reminderMinutes() != null && (input.reminderMinutes() < 0 || input.reminderMinutes() > MAX_REMINDER_MINUTES))
			throw new IllegalArgumentException("Nhắc lịch tối đa 7 ngày trước giờ bắt đầu");
		Recurrence recurrence = Recurrence.parse(input.recurrenceRule());
		if (recurrence != null && recurrence.until != null) {
			LocalDate first = input.startAt().atZone(access.zone(tenantId)).toLocalDate();
			if (recurrence.until.isBefore(first) || recurrence.until.isAfter(first.plusYears(2)))
				throw new IllegalArgumentException("Ngày kết thúc lặp phải sau ngày bắt đầu và trong vòng 2 năm");
		}
		return recurrence;
	}

	private void validateRange(Instant from, Instant to) {
		if (from == null || to == null || !to.isAfter(from) || Duration.between(from, to).compareTo(MAX_RANGE) > 0)
			throw new IllegalArgumentException("Khoảng thời gian xem lịch không hợp lệ (tối đa 92 ngày)");
	}

	private void apply(CalendarEvent event, EventRequest input, Recurrence recurrence) {
		event.apply(input.title().strip(), blankToNull(input.description()), input.type(), input.startAt(), input.endAt(),
				blankToNull(input.location()), blankToNull(input.onlineLink()), recurrence == null ? null : recurrence.toRule(),
				input.maxAttendees(), input.reminderMinutes());
	}

	private List<UUID> saveInvitees(CalendarEvent event, List<UUID> inviteeIds) {
		if (!"INVITED".equals(event.getAudience())) return List.of();
		if (inviteeIds == null || inviteeIds.isEmpty()) throw new IllegalArgumentException("Chọn ít nhất một người được mời");
		List<UUID> unique = List.copyOf(new LinkedHashSet<>(inviteeIds));
		for (UUID employeeId : unique) {
			if (groups.roleOf(event.getTenantId(), event.getGroupId(), employeeId).isEmpty())
				throw new IllegalArgumentException("Người được mời phải là thành viên của nhóm");
			invitees.save(new EventInvitee(event.getTenantId(), event.getId(), employeeId));
		}
		return unique;
	}

	private EventView view(CalendarEvent event, UUID me) {
		List<UUID> inviteeIds = "INVITED".equals(event.getAudience())
				? invitees.findByEventId(event.getId()).stream().map(EventInvitee::getEmployeeId).toList() : List.of();
		String groupName = event.getGroupId() == null ? null
				: groups.names(event.getTenantId(), List.of(event.getGroupId())).get(event.getGroupId());
		return new EventView(event.getId(), event.getGroupId(), groupName, event.getAudience(), event.getTitle(),
				event.getDescription(), event.getType(), event.getStartAt(), event.getEndAt(), event.getLocation(),
				event.getOnlineLink(), event.getRecurrenceRule(), event.getMaxAttendees(), event.getReminderMinutes(),
				event.getStatus(), event.getCreatedBy(), inviteeIds, canManage(event, me));
	}

	// ---------- Tiện ích ----------

	/** Báo read model đồ thị đọc lại sự kiện này (qua outbox, sau khi transaction commit). */
	private void changed(CalendarEvent event) {
		publisher.publishEvent(new CalendarEventChanged(event.getTenantId(), event.getId(), Instant.now()));
	}

	/** Khoá theo buổi để hai người cùng bấm "Tham dự" ở suất cuối không vượt giới hạn. */
	private void lock(UUID eventId, Instant key) {
		jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", (RowCallbackHandler) rs -> { }, "event:" + eventId + ":" + key);
	}

	private int notifyEmployees(UUID tenantId, Collection<UUID> employeeIds, String template, Map<String, String> params, String keyPrefix) {
		if (employeeIds.isEmpty()) return 0;
		Map<UUID, UUID> userOf = users.usersOfEmployees(employeeIds);
		for (UUID userId : userOf.values())
			notifications.notify(new NotificationCommand(tenantId, userId, template, params, Map.of("path", "/events"), null,
					keyPrefix + userId, null));
		return userOf.size();
	}

	private static List<UUID> without(Collection<UUID> ids, UUID me) {
		return ids.stream().filter(id -> !id.equals(me)).distinct().toList();
	}

	private static String format(Instant instant, ZoneId zone) {
		return TIME.format(instant.atZone(zone));
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
