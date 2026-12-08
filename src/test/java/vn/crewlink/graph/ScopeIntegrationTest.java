package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import vn.crewlink.support.OrgFixtures;

/** Phạm vi dữ liệu theo cây tổ chức: cây con, điều chuyển tạm, đổi cây có hiệu lực ngay, phân quyền. */
class ScopeIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ScopeQuery scopeQuery;
	private OrgFixtures org;
	private UUID tenant;
	private String hrToken;
	private LocalDate today;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); today = LocalDate.now(); org = new OrgFixtures(jdbc);
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "SCP-" + tenant);
		for (String code : new String[] {"GRAPH_SCOPE_QUERY", "GRAPH_SCOPE_SELF"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'graph') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
			if (code.endsWith("SELF")) jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", EMPLOYEE, permission);
		}
		hrToken = login(HR, null, "COMPANY", tenant);
	}
	private String login(UUID role, UUID employee, String scopeType, UUID scopeId) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		if (role != null) jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, ?, ?, ?)",
				UUID.randomUUID(), user, role, scopeType, scopeId, today.minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }

	private UUID employee(String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')", id, tenant, code, "NV " + code, PAST);
		return id;
	}
	private UUID unit(String code, UUID parent, UUID head) { return org.unit(tenant, code, parent, head, PAST); }
	private void assign(UUID employee, UUID unit, LocalDate from, LocalDate to) { org.assign(tenant, employee, unit, "PRIMARY", from, to); }
	private Set<UUID> scope(UUID manager, LocalDate from, LocalDate to) { return scopeQuery.employeesManagedBy(tenant, manager, from, to); }
	private void expectScope(UUID manager, LocalDate from, LocalDate to, UUID... expected) {
		assertThat(scope(manager, from, to)).containsExactlyInAnyOrder(expected);
	}

	@Test void managerSeesOnlyTheSubtreeOfUnitsTheyManage() {
		UUID a = employee("A"), b = employee("B"), e1 = employee("E1"), e2 = employee("E2"), e3 = employee("E3"), stranger = employee("ST");
		UUID root = unit("ROOT", null, a), div = unit("DIV", root, b), team = unit("TEAM", div, null), other = unit("OTHER", null, stranger);
		assign(e1, team, PAST, null); assign(e2, div, PAST, null); assign(e3, other, PAST, null);
		expectScope(a, today, today, e1, e2);                      // A: cả cây ROOT, không có e3
		expectScope(b, today, today, e1, e2);                      // B quản lý DIV: gồm TEAM bên dưới
		assertThat(scope(stranger, today, today)).containsExactly(e3);
		assertThat(scope(e1, today, today)).isEmpty();             // không quản lý đơn vị nào
		assertThat(scope(a, today, today)).doesNotContain(e3);
	}

	@Test void canceledAssignmentsAndOtherTenantsAreExcluded() {
		UUID a = employee("CA1"), x = employee("CX1"), y = employee("CY1");
		UUID team = unit("TEAM", null, a);
		org.cancelAssignment(org.assign(tenant, x, team, "PRIMARY", PAST, null));
		assign(y, team, PAST, null);
		expectScope(a, today, today, y);
	}

	@Test void temporaryTransferAppearsOnlyInReceivingUnitDuringTheTransferWindow() {
		UUID a = employee("TA"), c = employee("TC"), x = employee("TX");
		UUID teamA = unit("TEAMA", null, a), teamC = unit("TEAMC", null, c);
		LocalDate start = today.plusDays(10), end = today.plusDays(20);
		assign(x, teamA, PAST, start);
		org.assign(tenant, x, teamC, "TEMPORARY_TRANSFER", start, end);
		assign(x, teamA, end, null);                               // quay về đơn vị cũ khi hết điều chuyển tạm
		// Trước khi chuyển: chỉ A. Trong khoảng chuyển: chỉ C. Cắt ngang khoảng chuyển: cả hai.
		expectScope(a, today, start.minusDays(1), x);
		assertThat(scope(c, today, start.minusDays(1))).isEmpty();
		assertThat(scope(a, start, end.minusDays(1))).isEmpty();
		assertThat(scope(c, start, end.minusDays(1))).containsExactly(x);
		assertThat(scope(a, start.minusDays(2), start.plusDays(2))).containsExactly(x);
		assertThat(scope(c, start.minusDays(2), start.plusDays(2))).containsExactly(x);
		assertThat(scope(c, end, end.plusDays(5))).isEmpty();      // điều chuyển tạm đã hết hạn
	}

	@Test void managerRoleWindowLimitsWhoIsVisible() {
		UUID oldHead = employee("OH"), newHead = employee("NH"), x = employee("MX");
		UUID team = unit("TEAM", null, oldHead);
		assign(x, team, PAST, null);
		LocalDate handover = today.plusDays(5);
		org.reorganize(team, null, newHead, "Đơn vị TEAM", handover);
		assertThat(scope(oldHead, today, handover.minusDays(1))).containsExactly(x);
		assertThat(scope(oldHead, handover, handover.plusDays(3))).isEmpty();   // đã thôi quản lý từ ngày bàn giao
		assertThat(scope(newHead, handover, handover.plusDays(3))).containsExactly(x);
		assertThat(scope(newHead, today, handover.minusDays(1))).isEmpty();
	}

	@Test void orgTreeChangeTakesEffectImmediately() {
		UUID a = employee("CA"), c = employee("CC"), x = employee("CX");
		UUID rootA = unit("RA", null, a), rootC = unit("RC", null, c), team = unit("TEAM", rootA, null);
		assign(x, team, PAST, null);
		expectScope(a, today, today, x);
		assertThat(scope(c, today, today)).isEmpty();
		org.reorganize(team, rootC, null, "Đơn vị TEAM", today);     // chuyển TEAM sang cây của C từ hôm nay
		assertThat(scope(a, today, today)).isEmpty();
		assertThat(scope(c, today, today)).containsExactly(x);
		assertThat(scope(a, today.minusDays(1), today.minusDays(1))).containsExactly(x);   // lịch sử vẫn theo cây cũ
	}

	@SuppressWarnings("unchecked")
	@Test void restEndpointsEnforcePermissionsAndScope() {
		UUID a = employee("RA"), x = employee("RX"), outsider = UUID.randomUUID(), foreign = UUID.randomUUID();
		UUID team = unit("TEAM", null, a); assign(x, team, PAST, null);
		String from = today.toString(), base = "/api/graph/tenants/" + tenant + "/scope";
		var ok = rest.exchange(base + "?managerEmployeeId=" + a + "&from=" + from + "&to=" + from, HttpMethod.GET, auth(hrToken, null), Map.class);
		assertThat(ok.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Object>) ok.getBody().get("employeeIds")).containsExactly(x.toString());
		// /me theo nhân viên gắn với tài khoản (quản lý A đăng nhập).
		String managerToken = login(EMPLOYEE, a, "SELF", a);
		var mine = rest.exchange(base + "/me?from=" + from + "&to=" + from, HttpMethod.GET, auth(managerToken, null), Map.class);
		assertThat(mine.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat((List<Object>) mine.getBody().get("employeeIds")).containsExactly(x.toString());
		// Nhân viên thường không dùng được endpoint của người khác.
		assertThat(rest.exchange(base + "?managerEmployeeId=" + a + "&from=" + from + "&to=" + from, HttpMethod.GET, auth(managerToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base + "?managerEmployeeId=" + a + "&from=" + from + "&to=" + from, HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(base + "?managerEmployeeId=" + a + "&from=" + from + "&to=" + today.minusDays(1), HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base + "?managerEmployeeId=" + a + "&from=" + from + "&to=" + today.plusDays(400), HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base + "?managerEmployeeId=" + outsider + "&from=" + from + "&to=" + from, HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Khác')", foreign, "SCP-F-" + foreign);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'FX', 'NV khác', ?, 'ACTIVE')", outsider, foreign, PAST);
		assertThat(rest.exchange(base + "?managerEmployeeId=" + outsider + "&from=" + from + "&to=" + from, HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base + "/me?from=" + from + "&to=" + from, HttpMethod.GET, auth(login(EMPLOYEE, null, "COMPANY", tenant), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN); // chưa gắn nhân viên
	}
}
