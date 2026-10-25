package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.employee.EmployeeAssignmentChanged;
import vn.crewlink.organization.OrgUnitChanged;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Scope enforcement (#85): người có quyền theo phạm vi ORG_UNIT chỉ thấy nhân viên trong cây con mình quản lý
 * ở chấm công, nghỉ phép, lương; người điều chuyển tạm chỉ hiện trong đúng khoảng ngày; Neo4j lỗi thì từ chối (503).
 */
class ManagerScopeIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final LocalDate PAST = LocalDate.of(2020, 1, 1);
	private static final ParameterizedTypeReference<List<Map<String, Object>>> ROWS = new ParameterizedTypeReference<>() {};
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	@MockitoSpyBean ScopeQuery scopeQuery;
	private UUID tenant, manager, inTree, outside, transferred, unitA, unitB;
	private String managerToken, hrToken;
	private LocalDate today, transferFrom, transferTo;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); today = LocalDate.now();
		for (String code : new String[] {"ATTENDANCE_READ", "LEAVE_READ", "PAYROLL_READ", "SALARY_READ"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'test') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", EMPLOYEE, permission);
		}
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "MSC-" + tenant);
		manager = employee("M"); inTree = employee("IN"); outside = employee("OUT"); transferred = employee("TR");
		UUID otherHead = employee("OH");
		unitA = unit("A", manager); unitB = unit("B", otherHead);
		transferFrom = today.plusDays(10); transferTo = today.plusDays(20);
		assign(manager, unitA, PAST, null); assign(inTree, unitA, PAST, null); assign(outside, unitB, PAST, null);
		assign(transferred, unitB, PAST, null); assign(transferred, unitA, transferFrom, transferTo);
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
				assertThat(scopeQuery.employeesManagedBy(tenant, manager, today, today)).contains(inTree));
		await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
				assertThat(scopeQuery.employeesManagedBy(tenant, manager, transferFrom, transferFrom)).contains(transferred));
		Mockito.clearInvocations(scopeQuery);
		managerToken = login(HR, manager, "ORG_UNIT", unitA);
		hrToken = login(HR, null, "COMPANY", tenant);
		for (UUID e : List.of(inTree, outside, transferred)) {
			jdbc.update("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, day_type, status, work_code, calc_version, anomalies, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 'WORKDAY', 'INCOMPLETE', 'X', 1, '[\"MISSING_OUT\"]'::jsonb, now(), now())", UUID.randomUUID(), tenant, e, today);
			jdbc.update("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, day_type, status, work_code, calc_version, anomalies, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 'WORKDAY', 'INCOMPLETE', 'X', 1, '[\"MISSING_OUT\"]'::jsonb, now(), now())", UUID.randomUUID(), tenant, e, transferFrom.plusDays(1));
			jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, reason, status) VALUES (?, ?, ?, 'ANNUAL', ?, ?, 'phép', 'APPROVED')",
					UUID.randomUUID(), tenant, e, today, today);
			jdbc.update("INSERT INTO salary_records (id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, created_at, updated_at) VALUES (?, ?, ?, 10000000, 0, 'VND', ?, now(), now())",
					UUID.randomUUID(), tenant, e, PAST);
		}
	}
	@AfterEach void reset() { Mockito.reset(scopeQuery); }

	private String login(UUID role, UUID employee, String scopeType, UUID scopeId) {
		UUID user = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(user.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), employee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, ?, ?, ?)",
				UUID.randomUUID(), user, role, scopeType, scopeId, today.minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private UUID employee(String code) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')", id, tenant, code, "NV " + code, PAST);
		return id;
	}
	private UUID unit(String code, UUID head) {
		UUID id = UUID.randomUUID();
		publish(new OrgUnitChanged(id, tenant, code, UUID.randomUUID(), null, "Đơn vị " + code, head, PAST, null, Instant.now()));
		return id;
	}
	private void assign(UUID employee, UUID unit, LocalDate from, LocalDate to) {
		publish(new EmployeeAssignmentChanged(UUID.randomUUID(), tenant, employee, unit, null, null, null, "PRIMARY", from, to, Instant.now()));
	}
	private void publish(Object event) { transactions.executeWithoutResult(s -> publisher.publishEvent(event)); }
	private <T> ResponseEntity<T> get(String jwt, String path, ParameterizedTypeReference<T> type) {
		HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt);
		ResponseEntity<String> raw = rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), String.class);
		if (!raw.getStatusCode().is2xxSuccessful()) throw new AssertionError("HTTP " + raw.getStatusCode() + " " + raw.getBody() + " for " + path);
		return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), type);
	}
	private HttpStatus status(String jwt, String path) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt);
		return HttpStatus.valueOf(rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), String.class).getStatusCode().value()); }
	private ResponseEntity<Map> getMap(String jwt, String path) {
		HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt);
		return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(h), Map.class);
	}
	private List<String> employeeIds(ResponseEntity<List<Map<String, Object>>> response) {
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody().stream().map(r -> (String) r.get("employeeId")).distinct().toList();
	}
	private String attendance() { return "/api/attendance/tenants/" + tenant; }

	@Test void managerSeesOnlyEmployeesInTheirSubtreeInAttendanceLists() {
		String path = attendance() + "/anomalies?from=" + today + "&to=" + today;
		assertThat(employeeIds(get(managerToken, path, ROWS))).containsExactlyInAnyOrder(inTree.toString());
		assertThat(employeeIds(get(hrToken, path, ROWS))).containsExactlyInAnyOrder(inTree.toString(), outside.toString(), transferred.toString());
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + inTree + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.OK);
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + outside + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(status(null, path)).isEqualTo(HttpStatus.UNAUTHORIZED);
	}

	@Test void temporarilyTransferredEmployeeIsVisibleOnlyInsideTheTransferWindow() {
		String during = attendance() + "/anomalies?from=" + transferFrom.plusDays(1) + "&to=" + transferFrom.plusDays(1);
		assertThat(employeeIds(get(managerToken, during, ROWS))).containsExactlyInAnyOrder(inTree.toString(), transferred.toString());
		String before = attendance() + "/anomalies?from=" + today + "&to=" + today;
		assertThat(employeeIds(get(managerToken, before, ROWS))).doesNotContain(transferred.toString());
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + transferred + "&from=" + transferFrom.plusDays(1) + "&to=" + transferFrom.plusDays(1))).isEqualTo(HttpStatus.OK);
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + transferred + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + transferred + "&from=" + transferTo.plusDays(1) + "&to=" + transferTo.plusDays(2))).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void leaveAndSalaryAreScopedToTheSubtree() {
		String leave = "/api/leave/tenants/" + tenant + "/employees/%s/requests?year=" + today.getYear();
		assertThat(status(managerToken, leave.formatted(inTree))).isEqualTo(HttpStatus.OK);
		assertThat(status(managerToken, leave.formatted(outside))).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(status(hrToken, leave.formatted(outside))).isEqualTo(HttpStatus.OK);
		String current = "/api/salary/tenants/" + tenant + "/current";
		assertThat(employeeIds(get(managerToken, current, ROWS))).containsExactly(inTree.toString());
		assertThat(employeeIds(get(hrToken, current, ROWS))).containsExactlyInAnyOrder(inTree.toString(), outside.toString(), transferred.toString());
		String history = "/api/salary/tenants/" + tenant + "/employees/%s/history";
		assertThat(status(managerToken, history.formatted(inTree))).isEqualTo(HttpStatus.OK);
		assertThat(status(managerToken, history.formatted(outside))).isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test void payslipsAreScopedToTheSubtree() {
		UUID run = UUID.randomUUID();
		jdbc.update("INSERT INTO payroll_runs (id, tenant_id, year, month, status, standard_days, variance_threshold, calculated_by, calculated_at, locked_by, locked_at, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, 'LOCKED', 26, 10, ?, now(), ?, now(), now(), now())", run, tenant, today.getYear(), today.getMonthValue(), UUID.randomUUID(), UUID.randomUUID());
		for (UUID e : List.of(inTree, outside))
			jdbc.update("INSERT INTO payroll_payslips (id, run_id, tenant_id, employee_id, status, gross, deductions, net, created_at, updated_at) VALUES (?, ?, ?, ?, 'OK', 100, 10, 90, now(), now())",
					UUID.randomUUID(), run, tenant, e);
		String base = "/api/payroll/tenants/" + tenant + "/runs/" + run + "/payslips";
		assertThat(employeeIds(get(managerToken, base, ROWS))).containsExactly(inTree.toString());
		assertThat(employeeIds(get(hrToken, base, ROWS))).containsExactlyInAnyOrder(inTree.toString(), outside.toString());
		assertThat(status(managerToken, base + "/" + inTree)).isEqualTo(HttpStatus.OK);
		assertThat(status(managerToken, base + "/" + outside)).isEqualTo(HttpStatus.FORBIDDEN);
		String yearly = "/api/payroll/tenants/" + tenant + "/employees/%s/payslips?year=" + today.getYear();
		assertThat(status(managerToken, yearly.formatted(outside))).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(status(managerToken, yearly.formatted(inTree))).isEqualTo(HttpStatus.OK);
	}

	@Test void graphOutageDeniesScopedAccessWithAClearMessageButNotCompanyOrSelf() {
		doThrow(new GraphUnavailableException("Neo4j down", new RuntimeException("x"))).when(scopeQuery).employeesManagedBy(any(), any(), any(), any());
		var list = getMap(managerToken, attendance() + "/anomalies?from=" + today + "&to=" + today);
		assertThat(list.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat((String) list.getBody().get("detail")).contains("phạm vi").contains("không khả dụng");
		assertThat(status(managerToken, attendance() + "/daily?employeeId=" + inTree + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		// COMPANY và SELF không cần đồ thị nên vẫn dùng được; quản lý cũng vẫn xem được dữ liệu của chính mình.
		assertThat(status(hrToken, attendance() + "/anomalies?from=" + today + "&to=" + today)).isEqualTo(HttpStatus.OK);
		String employeeToken = login(EMPLOYEE, inTree, "SELF", null);
		assertThat(status(employeeToken, attendance() + "/daily?employeeId=" + inTree + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.OK);
		assertThat(status(employeeToken, attendance() + "/daily?employeeId=" + outside + "&from=" + today + "&to=" + today)).isEqualTo(HttpStatus.FORBIDDEN);
	}

	/** Đo ảnh hưởng của lọc theo cây tổ chức lên danh sách lớn: chi phí thêm chủ yếu là lần hỏi ScopeQuery, không theo số dòng. */
	@Test void largeListStaysFast() {
		LocalDate start = today.plusDays(100);
		for (UUID e : List.of(inTree, outside))
			jdbc.batchUpdate("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, day_type, status, work_code, calc_version, anomalies, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 'WORKDAY', 'INCOMPLETE', 'X', 1, '[\"MISSING_OUT\"]'::jsonb, now(), now())",
					java.util.stream.IntStream.range(0, 2000).mapToObj(d -> new Object[] {UUID.randomUUID(), tenant, e, start.plusDays(d)}).toList());
		String path = attendance() + "/anomalies?from=" + start + "&to=" + start.plusDays(1999);
		get(hrToken, path, ROWS); get(managerToken, path, ROWS);   // làm nóng JIT/cache
		long t0 = System.nanoTime(); var all = get(hrToken, path, ROWS); long hr = (System.nanoTime() - t0) / 1_000_000;
		t0 = System.nanoTime(); var scoped = get(managerToken, path, ROWS); long mgr = (System.nanoTime() - t0) / 1_000_000;
		System.out.println("PERF anomalies 4000 dòng, khoảng 2000 ngày: COMPANY=" + hr + "ms, ORG_UNIT=" + mgr + "ms (trả " + scoped.getBody().size() + "/" + all.getBody().size() + " dòng)");
		assertThat(all.getBody()).hasSizeGreaterThanOrEqualTo(4000);
		assertThat(scoped.getBody()).hasSizeGreaterThanOrEqualTo(2000).hasSizeLessThan(all.getBody().size());
		assertThat(mgr).isLessThan(Math.max(5000, hr * 5));
	}
}
