package vn.crewlink.events.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/** Đặt trong package internal để gọi thẳng EventService.sendDueReminders thay vì chờ job chạy mỗi phút. */
class EventIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired EventService service;
	private UUID tenant, owner, member, outsider, eventOnlyRole;
	private String ownerToken, memberToken, outsiderToken, groupId;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "EVENT-" + tenant);
		eventOnlyRole = UUID.randomUUID();
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, 'Chỉ xem lịch')", eventOnlyRole, "EVT_" + eventOnlyRole.toString().replace("-", ""));
		for (String code : new String[] {"GROUP_READ", "GROUP_CREATE", "GROUP_JOIN", "EVENT_READ", "EVENT_COMPANY_MANAGE"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, code.startsWith("EVENT") ? "events" : "groups");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
			if (!code.equals("EVENT_COMPANY_MANAGE"))
				jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", eventOnlyRole, permission);
		}
		owner = employee("E1", "Nguyễn Chủ");
		member = employee("E2", "Trần Thành");
		outsider = employee("E3", "Lê Ngoài");
		ownerToken = login(owner, HR);
		memberToken = login(member, eventOnlyRole);
		outsiderToken = login(outsider, eventOnlyRole);
		var group = rest.postForEntity("/api/groups/tenants/" + tenant + "/groups", auth(ownerToken, Map.of("name", "Phòng Kỹ thuật",
				"type", "DEPARTMENT", "visibility", "PUBLIC")), Map.class);
		assertThat(group.getStatusCode()).as("%s", group.getBody()).isEqualTo(HttpStatus.CREATED);
		groupId = (String) group.getBody().get("id");
		assertThat(rest.postForEntity("/api/groups/tenants/" + tenant + "/groups/" + groupId + "/join", auth(memberToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	private UUID employee(String code, String name) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				id, tenant, code, name, LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID employeeId, UUID role) {
		UUID user = UUID.randomUUID();
		String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private String base() { return "/api/events/tenants/" + tenant; }

	private static Instant tomorrowAt(int hourUtc) {
		return Instant.now().truncatedTo(ChronoUnit.DAYS).plus(Duration.ofDays(1)).plus(Duration.ofHours(hourUtc));
	}

	private Map<String, Object> eventBody(String audience, Instant start, Map<String, Object> extra) {
		Map<String, Object> body = new HashMap<>(Map.of("title", "Họp tuần", "type", "MEETING", "audience", audience,
				"startAt", start.toString(), "endAt", start.plus(Duration.ofHours(1)).toString()));
		if (!audience.equals("COMPANY")) body.put("groupId", groupId);
		body.putAll(extra);
		return body;
	}

	private ResponseEntity<Map> create(String token, Map<String, Object> body) {
		return rest.postForEntity(base() + "/events", auth(token, body), Map.class);
	}

	private String createOk(Map<String, Object> body) {
		var created = create(ownerToken, body);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) created.getBody().get("id");
	}

	private List<Map<String, Object>> calendar(String token, int days) {
		Instant from = Instant.now().truncatedTo(ChronoUnit.HOURS);
		var response = rest.exchange(base() + "/calendar?from=" + from + "&to=" + from.plus(Duration.ofDays(days)),
				HttpMethod.GET, auth(token, null), LIST);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	private ResponseEntity<Map> rsvp(String token, String eventId, Object key, String status) {
		return rest.exchange(base() + "/events/" + eventId + "/rsvp", HttpMethod.PUT,
				auth(token, Map.of("occurrenceKey", key, "status", status)), Map.class);
	}

	@Test void groupEventIsVisibleToMembersAndRsvpRespectsCapacity() {
		String eventId = createOk(eventBody("GROUP", tomorrowAt(2), Map.of("maxAttendees", 1)));

		var memberView = calendar(memberToken, 3);
		assertThat(memberView).extracting(o -> o.get("eventId")).containsExactly(eventId);
		assertThat(calendar(outsiderToken, 3)).isEmpty();
		Object key = memberView.getFirst().get("occurrenceKey");

		assertThat(rsvp(ownerToken, eventId, key, "GOING").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rsvp(memberToken, eventId, key, "GOING").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rsvp(memberToken, eventId, key, "MAYBE").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rsvp(outsiderToken, eventId, key, "GOING").getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rsvp(memberToken, eventId, key, "MAYBE_NOT").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		var attendees = rest.exchange(base() + "/events/" + eventId + "/attendees?occurrence=" + key, HttpMethod.GET, auth(memberToken, null), LIST);
		assertThat(attendees.getBody()).hasSize(2);
		assertThat(calendar(memberToken, 3).getFirst().get("goingCount")).isEqualTo(1);

		// Thành viên thường không sửa/huỷ được; sự kiện không tồn tại trả 404.
		assertThat(rest.exchange(base() + "/events/" + eventId, HttpMethod.DELETE, auth(memberToken, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base() + "/events/" + UUID.randomUUID(), HttpMethod.GET, auth(memberToken, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(create(memberToken, eventBody("GROUP", tomorrowAt(5), Map.of())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Sửa thông tin không đổi giờ thì giữ nguyên trả lời tham dự; buổi ở tương lai xa chưa điểm danh được.
		var renamed = rest.exchange(base() + "/events/" + eventId, HttpMethod.PUT,
				auth(ownerToken, eventBody("GROUP", tomorrowAt(2), Map.of("title", "Họp tuần (đổi phòng)", "location", "Phòng B", "maxAttendees", 1))), Map.class);
		assertThat(renamed.getStatusCode()).as("%s", renamed.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(renamed.getBody().get("title")).isEqualTo("Họp tuần (đổi phòng)");
		assertThat(calendar(memberToken, 3).getFirst().get("myRsvp")).isEqualTo("MAYBE");
		assertThat(rest.exchange(base() + "/events/" + eventId + "/attendance", HttpMethod.PUT,
				auth(ownerToken, Map.of("occurrenceKey", key, "employeeId", member.toString(), "present", true)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);

		assertThat(rest.exchange(base() + "/events/" + eventId, HttpMethod.DELETE, auth(ownerToken, null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(calendar(memberToken, 3)).isEmpty();
	}

	@Test void recurringOccurrencesCanBeCancelledOrMovedOneByOne() {
		String eventId = createOk(eventBody("GROUP", tomorrowAt(2), Map.of("recurrenceRule", "FREQ=WEEKLY;COUNT=4")));
		var occurrences = calendar(memberToken, 35);
		assertThat(occurrences).hasSize(4);
		Object second = occurrences.get(1).get("occurrenceKey");
		Object third = occurrences.get(2).get("occurrenceKey");

		assertThat(rest.exchange(base() + "/events/" + eventId + "/occurrences", HttpMethod.PUT,
				auth(ownerToken, Map.of("originalStart", second, "cancelled", true)), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		Instant movedStart = Instant.parse((String) third).plus(Duration.ofHours(3));
		assertThat(rest.exchange(base() + "/events/" + eventId + "/occurrences", HttpMethod.PUT,
				auth(ownerToken, Map.of("originalStart", third, "cancelled", false, "newStart", movedStart.toString(),
						"newEnd", movedStart.plus(Duration.ofHours(1)).toString())), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

		var after = calendar(memberToken, 35);
		assertThat(after).hasSize(3);
		var moved = after.stream().filter(o -> o.get("occurrenceKey").equals(third)).findFirst().orElseThrow();
		assertThat(moved.get("moved")).isEqualTo(true);
		assertThat(Instant.parse((String) moved.get("startAt"))).isEqualTo(movedStart);

		// Trả lời theo giờ gốc vẫn đúng buổi đã dời; buổi đã huỷ và buổi không tồn tại bị từ chối.
		assertThat(rsvp(memberToken, eventId, third, "GOING").getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rsvp(memberToken, eventId, second, "GOING").getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rsvp(memberToken, eventId, Instant.parse((String) third).plus(Duration.ofMinutes(1)).toString(), "GOING").getStatusCode())
				.isEqualTo(HttpStatus.NOT_FOUND);

		assertThat(create(ownerToken, eventBody("GROUP", tomorrowAt(4), Map.of("recurrenceRule", "FREQ=YEARLY;COUNT=2"))).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(create(ownerToken, eventBody("GROUP", tomorrowAt(4), Map.of("recurrenceRule", "FREQ=DAILY"))).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(create(ownerToken, eventBody("GROUP", Instant.now().minus(Duration.ofDays(1)), Map.of())).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
	}

	@Test void invitedAndCompanyEventsFollowTheirAudience() {
		UUID colleague = employee("E4", "Phạm Đồng Nghiệp");
		String colleagueToken = login(colleague, eventOnlyRole);
		rest.postForEntity("/api/groups/tenants/" + tenant + "/groups/" + groupId + "/join", auth(colleagueToken, null), Map.class);

		String invited = createOk(eventBody("INVITED", tomorrowAt(2), Map.of("inviteeIds", List.of(member.toString()))));
		assertThat(calendar(memberToken, 3)).extracting(o -> o.get("eventId")).contains(invited);
		assertThat(calendar(colleagueToken, 3)).extracting(o -> o.get("eventId")).doesNotContain(invited);
		assertThat(create(ownerToken, eventBody("INVITED", tomorrowAt(3), Map.of("inviteeIds", List.of(outsider.toString())))).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(create(ownerToken, eventBody("INVITED", tomorrowAt(3), Map.of())).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		// Sự kiện toàn công ty: người ngoài nhóm cũng thấy, nhưng chỉ ai có EVENT_COMPANY_MANAGE mới tạo được.
		String company = createOk(eventBody("COMPANY", tomorrowAt(6), Map.of()));
		assertThat(calendar(outsiderToken, 3)).extracting(o -> o.get("eventId")).containsExactly(company);
		assertThat(create(memberToken, eventBody("COMPANY", tomorrowAt(7), Map.of())).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(create(ownerToken, eventBody("COMPANY", tomorrowAt(7), Map.of("groupId", groupId))).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.getForEntity(base() + "/calendar?from=" + Instant.now() + "&to=" + Instant.now().plus(Duration.ofDays(1)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test void overlappingRsvpWarnsAndGroupChangesCleanUpEvents() {
		String first = createOk(eventBody("GROUP", tomorrowAt(2), Map.of()));
		String second = createOk(eventBody("GROUP", tomorrowAt(2).plus(Duration.ofMinutes(30)), Map.of()));
		var occurrences = calendar(memberToken, 3);
		Object firstKey = occurrences.stream().filter(o -> o.get("eventId").equals(first)).findFirst().orElseThrow().get("occurrenceKey");
		Object secondKey = occurrences.stream().filter(o -> o.get("eventId").equals(second)).findFirst().orElseThrow().get("occurrenceKey");

		assertThat((List<?>) rsvp(memberToken, first, firstKey, "GOING").getBody().get("conflicts")).isEmpty();
		var overlapping = rsvp(memberToken, second, secondKey, "GOING");
		assertThat(overlapping.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<?>) overlapping.getBody().get("conflicts")).hasSize(1);

		// Rời nhóm: các trả lời tham dự tương lai bị xoá qua domain event.
		assertThat(rest.exchange("/api/groups/tenants/" + tenant + "/groups/" + groupId + "/members/" + member, HttpMethod.DELETE,
				auth(memberToken, null), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM event_rsvps WHERE employee_id = ?", Integer.class, member)).isZero());

		// Xoá nhóm: mọi sự kiện của nhóm bị huỷ.
		assertThat(rest.exchange("/api/groups/tenants/" + tenant + "/groups/" + groupId, HttpMethod.DELETE, auth(ownerToken, null), Void.class)
				.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
				"SELECT count(*) FROM calendar_events WHERE group_id = ?::uuid AND status = 'SCHEDULED'", Integer.class, groupId)).isZero());
	}

	@Test void reminderIsSentOnceToPeopleGoing() {
		Instant start = Instant.now().plus(Duration.ofMinutes(30)).truncatedTo(ChronoUnit.SECONDS);
		String eventId = createOk(eventBody("GROUP", start, Map.of("reminderMinutes", 30)));
		Object key = calendar(memberToken, 1).getFirst().get("occurrenceKey");
		assertThat(rsvp(memberToken, eventId, key, "GOING").getStatusCode()).isEqualTo(HttpStatus.OK);

		Instant due = start.minus(Duration.ofMinutes(29));
		assertThat(service.sendDueReminders(due)).isEqualTo(1);
		service.sendDueReminders(due.plus(Duration.ofMinutes(1)));
		Integer reminders = jdbc.queryForObject("""
				SELECT count(DISTINCT k) FROM (
					SELECT idempotency_key k FROM notification_message WHERE tenant_id = ?
					UNION ALL SELECT idempotency_key FROM notification_history WHERE tenant_id = ?) x
				WHERE k LIKE 'event:reminder:%'
				""", Integer.class, tenant, tenant);
		assertThat(reminders).isEqualTo(1);
		// Chưa tới giờ nhắc thì không gửi.
		assertThat(service.sendDueReminders(start.minus(Duration.ofMinutes(45)))).isZero();

		// Còn dưới 30 phút là điểm danh được; chỉ người quản lý sự kiện được điểm danh.
		var present = rest.exchange(base() + "/events/" + eventId + "/attendance", HttpMethod.PUT,
				auth(ownerToken, Map.of("occurrenceKey", key, "employeeId", member.toString(), "present", true)), Map.class);
		assertThat(present.getStatusCode()).as("%s", present.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(present.getBody().get("checkedIn")).isEqualTo(true);
		assertThat(rest.exchange(base() + "/events/" + eventId + "/attendance", HttpMethod.PUT,
				auth(memberToken, Map.of("occurrenceKey", key, "employeeId", member.toString(), "present", true)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void walkInCheckInNeedsAudienceAndAttendeesCarryEmployeeCode() {
		Instant start = Instant.now().plus(Duration.ofMinutes(20)).truncatedTo(ChronoUnit.SECONDS);
		String eventId = createOk(eventBody("GROUP", start, Map.of()));
		Object key = calendar(ownerToken, 1).getFirst().get("occurrenceKey");

		// Thành viên nhóm chưa trả lời vẫn được điểm danh có mặt (ghi nhận là Tham dự).
		var walkIn = rest.exchange(base() + "/events/" + eventId + "/attendance", HttpMethod.PUT,
				auth(ownerToken, Map.of("occurrenceKey", key, "employeeId", member.toString(), "present", true)), Map.class);
		assertThat(walkIn.getStatusCode()).as("%s", walkIn.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(walkIn.getBody()).containsEntry("status", "GOING").containsEntry("checkedIn", true).containsEntry("code", "E2");
		// Người ngoài nhóm không thuộc đối tượng nên không được thêm qua điểm danh.
		assertThat(rest.exchange(base() + "/events/" + eventId + "/attendance", HttpMethod.PUT,
				auth(ownerToken, Map.of("occurrenceKey", key, "employeeId", outsider.toString(), "present", true)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.BAD_REQUEST);

		var attendees = rest.exchange(base() + "/events/" + eventId + "/attendees?occurrence=" + key, HttpMethod.GET, auth(ownerToken, null), LIST);
		assertThat(attendees.getBody()).singleElement().satisfies(a -> {
			assertThat(a).containsEntry("code", "E2").containsEntry("fullName", "Trần Thành").containsEntry("checkedIn", true);
		});
	}
}
