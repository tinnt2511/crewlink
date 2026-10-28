package vn.crewlink.groups;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.support.AbstractIntegrationTest;

class GroupIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant, ownerEmployee, memberEmployee;
	private String ownerToken, memberToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "GROUP-" + tenant);
		for (String code : new String[] {"GROUP_READ", "GROUP_CREATE", "GROUP_JOIN"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'groups') ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		ownerEmployee = employee("E1", "Nguyễn Chủ");
		memberEmployee = employee("E2", "Trần Thành");
		ownerToken = login(UUID.randomUUID(), ownerEmployee, HR);
		memberToken = login(UUID.randomUUID(), memberEmployee, HR);
	}

	private UUID employee(String code, String name) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')",
				id, tenant, code, name, LocalDate.of(2020, 1, 1));
		return id;
	}

	private String login(UUID user, UUID linkedEmployee, UUID role) {
		String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
				user, phone, passwords.encode("Pass@123"), linkedEmployee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, role, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}

	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}

	private String base() { return "/api/groups/tenants/" + tenant + "/groups"; }

	private String createGroup(String visibility) {
		var created = rest.postForEntity(base(), auth(ownerToken, Map.of("name", "Phòng Kỹ thuật", "type", "DEPARTMENT",
				"visibility", visibility)), Map.class);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(created.getBody().get("createdAt")).as("createdAt phải có ngay trong phản hồi tạo mới").isNotNull();
		return (String) created.getBody().get("id");
	}

	@Test void publicGroupLifecycleKeepsOneOwnerAndRoleHistory() {
		String groupId = createGroup("PUBLIC");

		var join = rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class);
		assertThat(join.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(join.getBody().get("joined")).isEqualTo(true);
		assertThat(rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);

		var members = rest.exchange(base() + "/" + groupId + "/members", HttpMethod.GET, auth(memberToken, null), List.class);
		assertThat(members.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(members.getBody()).hasSize(2);

		var promote = rest.exchange(base() + "/" + groupId + "/members/" + memberEmployee + "/role", HttpMethod.PUT,
				auth(ownerToken, Map.of("role", "ADMIN")), Map.class);
		assertThat(promote.getStatusCode()).as("%s", promote.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(promote.getBody().get("role")).isEqualTo("ADMIN");
		// Đổi vai trò phải đóng bản ghi cũ và mở bản ghi mới, không ghi đè.
		assertThat(jdbc.queryForObject("SELECT count(*) FROM group_member_role_history WHERE group_id = ?::uuid AND employee_id = ?",
				Integer.class, groupId, memberEmployee)).isEqualTo(2);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM group_member_role_history WHERE group_id = ?::uuid AND employee_id = ? AND effective_to IS NULL",
				Integer.class, groupId, memberEmployee)).isEqualTo(1);

		// Chủ nhóm duy nhất không được rời nhóm.
		assertThat(rest.exchange(base() + "/" + groupId + "/members/" + ownerEmployee, HttpMethod.DELETE,
				auth(ownerToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		// Quản trị nhóm không được xoá chủ nhóm.
		assertThat(rest.exchange(base() + "/" + groupId + "/members/" + ownerEmployee, HttpMethod.DELETE,
				auth(memberToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		assertThat(rest.exchange(base() + "/" + groupId + "/members/" + memberEmployee, HttpMethod.DELETE,
				auth(memberToken, null), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange(base() + "/mine", HttpMethod.GET, auth(memberToken, null), List.class).getBody()).isEmpty();
	}

	@Test void privateGroupRequiresApproval() {
		String groupId = createGroup("PRIVATE");

		var join = rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class);
		assertThat(join.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(join.getBody().get("joined")).isEqualTo(false);
		String requestId = (String) join.getBody().get("requestId");
		assertThat(rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);

		// Chưa là thành viên thì không xem được danh sách của nhóm riêng tư, cũng không duyệt được.
		assertThat(rest.exchange(base() + "/" + groupId + "/members", HttpMethod.GET, auth(memberToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base() + "/" + groupId + "/requests", HttpMethod.GET, auth(memberToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		var pending = rest.exchange(base() + "/" + groupId + "/requests", HttpMethod.GET, auth(ownerToken, null), List.class);
		assertThat(pending.getBody()).hasSize(1);

		var review = rest.exchange(base() + "/" + groupId + "/requests/" + requestId, HttpMethod.PUT,
				auth(ownerToken, Map.of("approve", true)), Map.class);
		assertThat(review.getStatusCode()).as("%s", review.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(review.getBody().get("status")).isEqualTo("APPROVED");
		assertThat(rest.exchange(base() + "/" + groupId + "/requests/" + requestId, HttpMethod.PUT,
				auth(ownerToken, Map.of("approve", true)), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		assertThat(rest.exchange(base() + "/" + groupId + "/members", HttpMethod.GET, auth(memberToken, null), List.class)
				.getBody()).hasSize(2);
	}

	@Test void deleteIsSoftAndOnlyForOwner() {
		String groupId = createGroup("PUBLIC");
		rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class);

		assertThat(rest.exchange(base() + "/" + groupId, HttpMethod.DELETE, auth(memberToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base() + "/" + groupId, HttpMethod.DELETE, auth(ownerToken, null), Void.class)
				.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

		assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM employee_groups WHERE id = ?::uuid",
				Boolean.class, groupId)).isTrue();
		assertThat(rest.exchange(base() + "/" + groupId, HttpMethod.GET, auth(ownerToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void rejectsInvalidUnauthenticatedAndForbiddenCalls() {
		assertThat(rest.postForEntity(base(), auth(ownerToken, Map.of("name", " ", "type", "DEPARTMENT",
				"visibility", "PUBLIC")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.postForEntity(base(), auth(ownerToken, Map.of("name", "Nhóm", "type", "KHAC",
				"visibility", "PUBLIC")), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base() + "/" + UUID.randomUUID(), HttpMethod.GET, auth(ownerToken, null), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.getForEntity(base(), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

		UUID noGroupRole = UUID.randomUUID();
		jdbc.update("INSERT INTO roles (id, code, name) VALUES (?, ?, 'Không quyền nhóm')",
				noGroupRole, "NO_GROUP_" + noGroupRole.toString().replace("-", ""));
		String outsiderToken = login(UUID.randomUUID(), employee("E3", "Lê Ngoài"), noGroupRole);
		assertThat(rest.postForEntity(base(), auth(outsiderToken, Map.of("name", "Nhóm", "type", "PROJECT",
				"visibility", "PUBLIC")), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void membershipShowsPendingRequestAndManagerCanAddMemberDirectly() {
		String groupId = createGroup("PRIVATE");
		String membership = base() + "/" + groupId + "/membership";

		var before = rest.exchange(membership, HttpMethod.GET, auth(memberToken, null), Map.class);
		assertThat(before.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(before.getBody().get("role")).isNull();
		assertThat(before.getBody().get("pendingRequestId")).isNull();

		String requestId = (String) rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class)
				.getBody().get("requestId");
		var pending = rest.exchange(membership, HttpMethod.GET, auth(memberToken, null), Map.class);
		assertThat(pending.getBody().get("pendingRequestId")).isEqualTo(requestId);
		assertThat(rest.exchange(membership, HttpMethod.GET, auth(ownerToken, null), Map.class).getBody().get("role")).isEqualTo("OWNER");

		// Thành viên thường không được thêm người khác.
		UUID colleague = employee("E4", "Phạm Đồng Nghiệp");
		var added = rest.postForEntity(base() + "/" + groupId + "/members", auth(ownerToken, Map.of("employeeId", memberEmployee)), Map.class);
		assertThat(added.getStatusCode()).as("%s", added.getBody()).isEqualTo(HttpStatus.CREATED);
		assertThat(added.getBody().get("role")).isEqualTo("MEMBER");
		assertThat(rest.postForEntity(base() + "/" + groupId + "/members", auth(memberToken, Map.of("employeeId", colleague)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Thêm trực tiếp người đang chờ thì yêu cầu được duyệt luôn.
		var after = rest.exchange(membership, HttpMethod.GET, auth(memberToken, null), Map.class);
		assertThat(after.getBody().get("role")).isEqualTo("MEMBER");
		assertThat(after.getBody().get("pendingRequestId")).isNull();
		assertThat(jdbc.queryForObject("SELECT status FROM group_join_requests WHERE id = ?::uuid", String.class, requestId)).isEqualTo("APPROVED");

		assertThat(rest.postForEntity(base() + "/" + groupId + "/members", auth(ownerToken, Map.of("employeeId", memberEmployee)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.postForEntity(base() + "/" + groupId + "/members", auth(ownerToken, Map.of("employeeId", UUID.randomUUID())), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.postForEntity(base() + "/" + groupId + "/members", auth(ownerToken, Map.of("employeeId", colleague)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.exchange(base() + "/" + groupId + "/members", HttpMethod.GET, auth(ownerToken, null), List.class).getBody()).hasSize(3);
	}

	private org.springframework.http.ResponseEntity<Map> createChild(String token, String name, String parentId) {
		return rest.postForEntity(base(), auth(token, Map.of("name", name, "type", "PROJECT", "visibility", "PUBLIC", "parentId", parentId)), Map.class);
	}

	private String childOk(String name, String parentId) {
		var created = createChild(ownerToken, name, parentId);
		assertThat(created.getStatusCode()).as("%s", created.getBody()).isEqualTo(HttpStatus.CREATED);
		return (String) created.getBody().get("id");
	}

	private org.springframework.http.ResponseEntity<Map> move(String token, String groupId, String parentId) {
		return rest.exchange(base() + "/" + groupId + "/parent", HttpMethod.PUT,
				auth(token, java.util.Collections.singletonMap("parentId", parentId)), Map.class);
	}

	@Test void groupTreeEnforcesParentManagersCyclesDepthAndChildrenBeforeDelete() {
		String root = createGroup("PUBLIC");
		// Người không quản lý nhóm cha không gắn được nhóm con vào đó.
		assertThat(createChild(memberToken, "Dự án lạ", root).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(createChild(ownerToken, "Dự án ma", UUID.randomUUID().toString()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

		// Tối đa 5 cấp: root(1) → a(2) → b(3) → c(4) → d(5).
		String a = childOk("Khối A", root), b = childOk("Phòng B", a), c = childOk("Tổ C", b), d = childOk("Dự án D", c);
		assertThat(createChild(ownerToken, "Cấp 6", d).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		// Không tạo vòng: chuyển nhóm vào chính nó hoặc nhóm con của nó.
		assertThat(move(ownerToken, root, d).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(move(ownerToken, b, b).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		// Thành viên thường không chuyển được nhóm.
		assertThat(move(memberToken, a, null).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

		// Đưa a lên gốc rồi gắn lại: cây con a (4 cấp) dưới root (cấp 1) vừa đủ 5 cấp.
		var toRoot = move(ownerToken, a, null);
		assertThat(toRoot.getStatusCode()).as("%s", toRoot.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(toRoot.getBody().get("parentId")).isNull();
		assertThat(move(ownerToken, a, root).getStatusCode()).isEqualTo(HttpStatus.OK);
		// Gắn root dưới một nhóm gốc khác sẽ thành 6 cấp.
		String other = createGroup("PUBLIC");
		assertThat(move(ownerToken, root, other).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

		// Còn nhóm con thì chưa xoá được; xoá từ lá lên.
		assertThat(rest.exchange(base() + "/" + root, HttpMethod.DELETE, auth(ownerToken, null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.exchange(base() + "/" + d, HttpMethod.DELETE, auth(ownerToken, null), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);

		var tree = rest.exchange(base() + "/tree", HttpMethod.GET, auth(memberToken, null), List.class);
		assertThat(tree.getStatusCode()).isEqualTo(HttpStatus.OK);
		List<Map<String, Object>> nodes = tree.getBody();
		assertThat(nodes).extracting(n -> n.get("id")).containsExactlyInAnyOrder(root, a, b, c, other);
		Map<String, Object> nodeA = nodes.stream().filter(n -> a.equals(n.get("id"))).findFirst().orElseThrow();
		assertThat(nodeA.get("parentId")).isEqualTo(root);
		assertThat(((Number) nodeA.get("memberCount")).intValue()).isEqualTo(1);
		assertThat(nodes.stream().filter(n -> root.equals(n.get("id"))).findFirst().orElseThrow().get("parentId")).isNull();
	}

	private List<String> notificationKeys(String prefix) {
		return jdbc.queryForList("""
				SELECT DISTINCT k FROM (
					SELECT idempotency_key k FROM notification_message WHERE tenant_id = ?
					UNION ALL SELECT idempotency_key FROM notification_history WHERE tenant_id = ?) x
				WHERE k LIKE ?
				""", String.class, tenant, tenant, prefix + "%");
	}

	@Test void notifiesManagersOfRequestsAndMembersOfDecisionsAndDirectAdds() {
		String groupId = createGroup("PRIVATE");
		var join = rest.postForEntity(base() + "/" + groupId + "/join", auth(memberToken, null), Map.class);
		String requestId = (String) join.getBody().get("requestId");
		// Chủ nhóm được báo có yêu cầu mới.
		assertThat(notificationKeys("group:request:" + requestId + ":")).hasSize(1);

		assertThat(rest.exchange(base() + "/" + groupId + "/requests/" + requestId, HttpMethod.PUT,
				auth(ownerToken, Map.of("approve", false)), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(notificationKeys("group:decision:" + requestId + ":")).hasSize(1);

		// Thêm thẳng sau khi bị từ chối: người được thêm nhận thông báo riêng.
		assertThat(rest.postForEntity(base() + "/" + groupId + "/members", auth(ownerToken, Map.of("employeeId", memberEmployee)), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(notificationKeys("group:added:" + groupId + ":" + memberEmployee + ":")).hasSize(1);
	}
}
