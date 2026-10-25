package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

/** GRP-08 / EVT-09: projector nhóm và sự kiện sang Neo4j, gợi ý nhóm, gợi ý sự kiện, người hay cùng tham dự và đối soát. */
class SocialGraphIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	private UUID tenant;
	private String anToken, binhToken, chiToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "SOCIAL-" + tenant);
		for (String code : new String[] {"GROUP_READ", "GROUP_CREATE", "GROUP_JOIN", "EVENT_READ", "EVENT_COMPANY_MANAGE", "GRAPH_RECONCILE"}) {
			String module = code.startsWith("EVENT") ? "events" : code.startsWith("GRAPH") ? "graph" : "groups";
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, module);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		anToken = login(employee("S1", "Nguyễn An"));
		binhToken = login(employee("S2", "Trần Bình"));
		chiToken = login(employee("S3", "Lê Chi"));
	}

	private UUID employee(String code, String name) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				id, tenant, code, name, LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID employeeId) {
		UUID user = UUID.randomUUID();
		String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); if (jwt != null) headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private String group(String token, String name, String visibility) {
		var created = rest.postForEntity("/api/groups/tenants/" + tenant + "/groups", auth(token, Map.of("name", name, "type", "INTEREST",
				"visibility", visibility)), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) created.getBody().get("id");
	}

	private void join(String token, String groupId) {
		assertThat(rest.postForEntity("/api/groups/tenants/" + tenant + "/groups/" + groupId + "/join", auth(token, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	private String companyEvent(String title, Instant start) {
		var created = rest.postForEntity("/api/events/tenants/" + tenant + "/events", auth(anToken, Map.of("title", title, "type", "ACTIVITY",
				"audience", "COMPANY", "startAt", start.toString(), "endAt", start.plus(Duration.ofHours(2)).toString())), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) created.getBody().get("id");
	}

	private void going(String token, String eventId, Instant occurrence) {
		var answered = rest.exchange("/api/events/tenants/" + tenant + "/events/" + eventId + "/rsvp", HttpMethod.PUT,
				auth(token, Map.of("occurrenceKey", occurrence.toString(), "status", "GOING")), Map.class);
		assertThat(answered.getStatusCode()).as("%s", answered.getBody()).isEqualTo(HttpStatus.OK);
	}

	private List<Map<String, Object>> get(String token, String path) {
		var response = rest.exchange("/api/graph/tenants/" + tenant + "/me/" + path, HttpMethod.GET, auth(token, null), LIST);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}

	private long count(String cypher) {
		try (var session = neo4j.session()) { return session.run(cypher, Map.of("t", tenant.toString())).single().get(0).asLong(); }
	}

	@Test void suggestsPublicGroupsOfPeopleIKnowAndRepairsDriftOnReconcile() {
		String project = group(anToken, "Dự án X", "PUBLIC");
		join(binhToken, project);
		String badminton = group(binhToken, "Câu lạc bộ cầu lông", "PUBLIC");
		join(chiToken, badminton);
		group(binhToken, "Ban kín", "PRIVATE");
		String reading = group(chiToken, "Nhóm đọc sách", "PUBLIC");
		await().atMost(Duration.ofSeconds(20)).until(() -> count("MATCH (:Employee)-[r:MEMBER_OF]->(:Group {tenantId: $t}) RETURN count(r)") == 6);

		List<Map<String, Object>> suggestions = get(anToken, "group-suggestions?limit=5");
		assertThat(suggestions).extracting(s -> s.get("name")).containsExactly("Câu lạc bộ cầu lông", "Nhóm đọc sách");
		assertThat(suggestions.getFirst().get("knownNames")).isEqualTo(List.of("Trần Bình"));
		assertThat(suggestions.getFirst().get("reasons")).isEqualTo(List.of("GROUP"));
		assertThat(suggestions.get(1).get("reasons")).isEqualTo(List.of("POPULAR"));   // không quen ai: bù bằng nhóm đông người
		assertThat(suggestions.get(1).get("groupId")).isEqualTo(reading);
		// Nhóm riêng tư không bao giờ được gợi ý; nhóm mình đã ở cũng không.
		assertThat(suggestions).extracting(s -> s.get("name")).doesNotContain("Ban kín", "Dự án X");

		// Đã gửi yêu cầu / đã vào thì không gợi ý nữa.
		join(anToken, badminton);
		assertThat(get(anToken, "group-suggestions")).extracting(s -> s.get("name")).doesNotContain("Câu lạc bộ cầu lông");

		// Neo4j mất cạnh → đối soát phát hiện và dựng lại; lần sau không còn lệch.
		await().atMost(Duration.ofSeconds(20)).until(() -> count("MATCH (:Employee)-[r:MEMBER_OF]->(:Group {tenantId: $t}) RETURN count(r)") == 7);
		try (var session = neo4j.session()) {
			session.run("MATCH (:Employee)-[r:MEMBER_OF]->(g:Group {tenantId: $t, id: $g}) DELETE r", Map.of("t", tenant.toString(), "g", badminton)).consume();
		}
		var first = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(anToken, null), Map.class);
		assertThat(first.getStatusCode()).as("%s", first.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(((Number) first.getBody().get("driftBefore")).intValue()).isGreaterThanOrEqualTo(3);
		assertThat(count("MATCH (:Employee)-[r:MEMBER_OF]->(:Group {tenantId: $t}) RETURN count(r)")).isEqualTo(7);
		var second = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(anToken, null), Map.class);
		assertThat(((Number) second.getBody().get("driftBefore")).intValue()).isZero();
	}

	@Test void ranksUpcomingEventsByKnownPeopleGoingAndListsCoAttendees() {
		String project = group(anToken, "Dự án X", "PUBLIC");
		join(binhToken, project);
		Instant tomorrow = Instant.now().truncatedTo(ChronoUnit.DAYS).plus(Duration.ofDays(1)).plus(Duration.ofHours(3));
		String seminar = companyEvent("Hội thảo", tomorrow);
		String teambuilding = companyEvent("Teambuilding", tomorrow.plus(Duration.ofDays(2)));
		going(binhToken, teambuilding, tomorrow.plus(Duration.ofDays(2)));
		await().atMost(Duration.ofSeconds(20)).until(() -> count("MATCH (:Employee)-[r:ATTENDS]->(:Event {tenantId: $t}) RETURN count(r)") == 1
				&& count("MATCH (:Employee)-[r:MEMBER_OF]->(:Group {tenantId: $t}) RETURN count(r)") == 2);

		// Teambuilding muộn hơn nhưng có người quen (cùng nhóm) đi nên xếp trước Hội thảo.
		List<Map<String, Object>> suggestions = get(anToken, "event-suggestions");
		assertThat(suggestions).extracting(s -> s.get("eventId")).containsExactly(teambuilding, seminar);
		assertThat(suggestions.getFirst().get("knownNames")).isEqualTo(List.of("Trần Bình"));
		assertThat(suggestions.get(1).get("reasons")).isEqualTo(List.of("UPCOMING"));

		// Mình nhận tham dự thì sự kiện rời khỏi gợi ý và Bình thành người hay cùng tham dự.
		going(anToken, teambuilding, tomorrow.plus(Duration.ofDays(2)));
		await().atMost(Duration.ofSeconds(20)).until(() -> count("MATCH (:Employee)-[r:ATTENDS]->(:Event {tenantId: $t}) RETURN count(r)") == 2);
		assertThat(get(anToken, "event-suggestions")).extracting(s -> s.get("eventId")).containsExactly(seminar);
		List<Map<String, Object>> together = get(anToken, "co-attendees");
		assertThat(together).extracting(s -> s.get("fullName")).containsExactly("Trần Bình");
		assertThat(((Number) together.getFirst().get("sharedEvents")).intValue()).isEqualTo(1);
		assertThat(get(chiToken, "co-attendees")).isEmpty();

		// Huỷ sự kiện: không còn tính là cùng tham dự.
		assertThat(rest.exchange("/api/events/tenants/" + tenant + "/events/" + teambuilding, HttpMethod.DELETE, auth(anToken, null), Void.class)
				.getStatusCode().is2xxSuccessful()).isTrue();
		await().atMost(Duration.ofSeconds(20)).until(() -> count("MATCH (e:Event {tenantId: $t, status: 'CANCELLED'}) RETURN count(e)") == 1);
		assertThat(get(anToken, "co-attendees")).isEmpty();

		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/me/event-suggestions?limit=0", HttpMethod.GET, auth(anToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/me/group-suggestions", HttpMethod.GET, auth(null, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
