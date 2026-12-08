package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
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
import vn.crewlink.leave.LeaveKinds;
import vn.crewlink.support.AbstractIntegrationTest;
import vn.crewlink.support.OrgFixtures;

/** Chuỗi người duyệt động: cây tổ chức, điều chuyển tạm, nghỉ phép, ủy quyền; dữ liệu ghi thẳng vào Postgres. */
class ApproverChainIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private OrgFixtures org;
	private UUID tenant;
	private String token;
	private LocalDate today;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); today = LocalDate.now(); org = new OrgFixtures(jdbc);
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "APR-" + tenant);
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, 'GRAPH_APPROVER_QUERY', 'GRAPH_APPROVER_QUERY', 'graph') ON CONFLICT (code) DO NOTHING", UUID.randomUUID());
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = 'GRAPH_APPROVER_QUERY'", UUID.class);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		token = login(true);
	}
	private String login(boolean withRole) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"));
		if (withRole) jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, today.minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }

	private UUID employee(String code, String status) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, ?)", id, tenant, code, "NV " + code, PAST, status);
		return id;
	}
	private UUID employee(String code) { return employee(code, "ACTIVE"); }
	/** Tài khoản gắn nhân viên, để DelegationChanged (theo user) quy về nhân viên. */
	private UUID userOf(UUID employee) {
		UUID user = UUID.randomUUID();
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, 'x', ?, 'ACTIVE')",
				user, "08" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L)), employee);
		return user;
	}
	private UUID unit(String code, UUID parent, UUID head) { return org.unit(tenant, code, parent, head, PAST); }
	private void assign(UUID employee, UUID unit, LocalDate from) { org.assign(tenant, employee, unit, "PRIMARY", from, null); }
	@SuppressWarnings("unchecked")
	private List<String> chain(UUID employee, LocalDate date, int levels) {
		var response = rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + employee + "&date=" + date + "&levels=" + levels,
				HttpMethod.GET, auth(token, null), Map.class);
		assertThat(response.getStatusCode()).as("%s", response.getBody()).isEqualTo(HttpStatus.OK);
		return ((List<Map<String, Object>>) response.getBody().get("approvers")).stream().map(a -> (String) a.get("approverEmployeeId")).toList();
	}
	@SuppressWarnings("unchecked")
	private Map<String, Object> firstStep(UUID employee, LocalDate date) {
		return ((List<Map<String, Object>>) rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + employee + "&date=" + date + "&levels=1",
				HttpMethod.GET, auth(token, null), Map.class).getBody().get("approvers")).getFirst();
	}
	private void expectChain(UUID employee, LocalDate date, int levels, List<UUID> expected) {
		assertThat(chain(employee, date, levels)).containsExactlyElementsOf(expected.stream().map(UUID::toString).toList());
	}

	@Test void climbsOverUnitsWithoutManagerAndSkipsRequesterWhoIsHead() {
		UUID hRoot = employee("HR1"), hDiv = employee("HD1"), x = employee("X1");
		UUID root = unit("ROOT", null, hRoot), div = unit("DIV", root, hDiv), team = unit("TEAM", div, null);
		org.assign(tenant, x, team, "PRIMARY", PAST, today.plusDays(1));
		expectChain(x, today, 3, List.of(hDiv, hRoot));                      // TEAM không có trưởng → leo lên DIV rồi ROOT
		assertThat(chain(x, today, 1)).containsExactly(hDiv.toString());     // chỉ N cấp
		UUID headX = unit("TEAM2", div, x); assign(x, headX, today.plusDays(1)); // x là trưởng đơn vị mình → không tự duyệt
		expectChain(x, today.plusDays(1), 3, List.of(hDiv, hRoot));
		Map<String, Object> step = firstStep(x, today);
		assertThat(step).containsEntry("delegated", false).containsEntry("level", 1);
	}

	@Test void temporaryTransferUsesReceivingUnitAndPastDatesStillUseOldUnit() {
		UUID hRoot = employee("HR2"), hTeam = employee("HT2"), hTemp = employee("HP2"), x = employee("X2");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam), temp = unit("TEMP", root, hTemp);
		org.assign(tenant, x, team, "PRIMARY", PAST, today);                 // điều chuyển tạm đóng điều động cũ đúng ngày bắt đầu
		org.assign(tenant, x, temp, "TEMPORARY", today, today.plusDays(30));
		expectChain(x, today, 2, List.of(hTemp, hRoot));                      // theo đơn vị nhận
		expectChain(x, today.minusDays(1), 2, List.of(hTeam, hRoot));         // trước ngày điều chuyển vẫn theo đơn vị cũ (đã đóng)
		// Hết hạn điều chuyển tạm (không còn điều động nào hiệu lực) → không xác định được đơn vị.
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + x + "&date=" + today.plusDays(31), HttpMethod.GET,
				auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void canceledAssignmentIsIgnored() {
		UUID hRoot = employee("HR7"), hTeam = employee("HT7"), x = employee("X7");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		UUID assignment = org.assign(tenant, x, team, "PRIMARY", PAST, null);
		expectChain(x, today, 2, List.of(hTeam, hRoot));
		org.cancelAssignment(assignment);
		assertThat(rest.exchange("/api/graph/tenants/" + tenant + "/approvers?employeeId=" + x + "&date=" + today, HttpMethod.GET,
				auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void managerOnLeaveIsReplacedByDelegateAndSkippedWithoutOne() {
		UUID hRoot = employee("HR3"), hTeam = employee("HT3"), delegate = employee("DG3"), x = employee("X3");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		assign(x, team, PAST);
		expectChain(x, today, 2, List.of(hTeam, hRoot));
		org.leave(tenant, hTeam, LeaveKinds.ANNUAL, today, today.plusDays(2), "APPROVED");
		expectChain(x, today, 2, List.of(hRoot));                             // trưởng nghỉ, chưa có ủy quyền → bỏ qua
		UUID delegation = org.delegation(tenant, userOf(hTeam), userOf(delegate), today, today.plusDays(3));
		expectChain(x, today, 2, List.of(delegate, hRoot));                   // trưởng nghỉ → người được ủy quyền
		Map<String, Object> step = firstStep(x, today);
		assertThat(step).containsEntry("delegated", true).containsEntry("managerEmployeeId", hTeam.toString()).containsEntry("delegationId", delegation.toString());
		expectChain(x, today.plusDays(3), 2, List.of(hTeam, hRoot));          // hết nghỉ và hết ủy quyền → trưởng
	}

	@Test void pendingLeaveDoesNotCountAsAbsence() {
		UUID hRoot = employee("HR8"), hTeam = employee("HT8"), x = employee("X8");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		assign(x, team, PAST);
		org.leave(tenant, hTeam, LeaveKinds.ANNUAL, today, today.plusDays(2), "PENDING");
		expectChain(x, today, 2, List.of(hTeam, hRoot));
	}

	@Test void revokedDelegationAndInvalidDelegatesFallBackToManager() {
		UUID hRoot = employee("HR4"), hTeam = employee("HT4"), gone = employee("GN4", "TERMINATED"), x = employee("X4");
		UUID root = unit("ROOT", null, hRoot), team = unit("TEAM", root, hTeam);
		assign(x, team, PAST);
		UUID userManager = userOf(hTeam), userGone = userOf(gone);
		UUID userDelegate = userOf(employee("DG4"));
		UUID revoked = org.delegation(tenant, userManager, userDelegate, today, null);
		org.revokeDelegation(revoked);
		expectChain(x, today, 1, List.of(hTeam));                             // ủy quyền đã thu hồi → vẫn trưởng
		UUID toGone = org.delegation(tenant, userManager, userGone, today, null);
		expectChain(x, today, 1, List.of(hTeam));                             // người thay đã nghỉ việc
		org.revokeDelegation(toGone);
		// Người thay là chính người đề nghị: bỏ qua, quay về trưởng.
		org.delegation(tenant, userManager, userOf(x), today, null);
		expectChain(x, today, 1, List.of(hTeam));
	}

	@Test void samePersonManagingConsecutiveLevelsAppearsOnce() {
		UUID boss = employee("BS5"), x = employee("X5");
		UUID root = unit("ROOT", null, boss), div = unit("DIV", root, boss), team = unit("TEAM", div, null);
		assign(x, team, PAST);
		expectChain(x, today, 3, List.of(boss));
	}

	@Test void errorsAre400Then401Then403Then404() {
		UUID x = employee("X6"), other = UUID.randomUUID();
		String url = "/api/graph/tenants/" + tenant + "/approvers?employeeId=";
		assertThat(rest.exchange(url + x + "&levels=0", HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(login(false), null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(url + other, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);   // nhân viên không tồn tại
		assertThat(rest.exchange(url + x, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);       // chưa thuộc đơn vị nào
		UUID outsider = UUID.randomUUID(), foreign = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Khác')", foreign, "APR-F-" + foreign);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, 'FX', 'NV khác', ?, 'ACTIVE')", outsider, foreign, PAST);
		assertThat(rest.exchange(url + outsider, HttpMethod.GET, auth(token, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN); // nhân viên tenant khác
	}

	@Test void p95UnderFiftyMillisecondsOnFiveThousandEmployeeTree() {
		// Đường đi thật gồm 5 cấp có trưởng là nhân viên thật; xung quanh là cây 781 đơn vị / 5.000 nhân viên nhưng không nằm trên đường đi.
		List<UUID> heads = new ArrayList<>();
		for (int i = 0; i < 5; i++) heads.add(employee("PH" + i));
		UUID parent = null, top = null;
		for (int i = 0; i < 5; i++) { parent = unit("P" + i, parent, heads.get(i)); if (i == 0) top = parent; }
		UUID x = employee("XP"); assign(x, parent, PAST);
		seedBulkTree(top);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM employees WHERE tenant_id = ?", Long.class, tenant)).isGreaterThanOrEqualTo(5000);
		expectChain(x, today, 3, List.of(heads.get(4), heads.get(3), heads.get(2)));
		for (int i = 0; i < 10; i++) chain(x, today, 5);                      // làm nóng
		List<Long> millis = new ArrayList<>();
		for (int i = 0; i < 60; i++) {
			long start = System.nanoTime(); chain(x, today, 5); millis.add((System.nanoTime() - start) / 1_000_000);
		}
		Collections.sort(millis);
		assertThat(millis.get((int) Math.ceil(millis.size() * 0.95) - 1)).as("p95 (ms) của chuỗi 5 cấp, mọi mẫu: %s", millis).isLessThanOrEqualTo(50);
	}

	/** 5 + 25 + 125 + 625 = 780 đơn vị dưới {@code top}; mỗi đơn vị lá có một trưởng và 8 nhân viên (tổng 5.000 + 625 nhân viên). */
	private void seedBulkTree(UUID top) {
		UUID level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'NV', 100000)", position, top, level);
		List<UUID> layer = List.of(top);
		List<Object[]> units = new ArrayList<>(), versions = new ArrayList<>(), employees = new ArrayList<>(), assignments = new ArrayList<>(), managers = new ArrayList<>();
		for (int depth = 0; depth < 4; depth++) {
			List<UUID> next = new ArrayList<>();
			for (UUID p : layer)
				for (int i = 0; i < 5; i++) {
					UUID id = UUID.randomUUID(); next.add(id);
					units.add(new Object[] { id, tenant, "G-" + id });
					UUID head = depth == 3 ? UUID.randomUUID() : null;
					if (head != null) employees.add(new Object[] { head, tenant, "GH-" + head, PAST });
					versions.add(new Object[] { UUID.randomUUID(), id, p, "Ghost", head, PAST });
					if (depth == 3) for (int n = 0; n < 8; n++) {
						UUID e = UUID.randomUUID();
						employees.add(new Object[] { e, tenant, "GE-" + e, PAST });
						assignments.add(new Object[] { UUID.randomUUID(), e, id, position, "PRIMARY", PAST });
					}
				}
			layer = next;
		}
		jdbc.batchUpdate("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", units);
		jdbc.batchUpdate("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, head_employee_id, effective_from) VALUES (?, ?, ?, ?, ?, ?)", versions);
		jdbc.batchUpdate("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'Ghost', ?, 'ACTIVE')", employees);
		jdbc.batchUpdate("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, ?, ?)", assignments);
	}
}
