package vn.crewlink.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import vn.crewlink.payroll.PayrollLineageQuery;
import vn.crewlink.payroll.PayrollRunLocked;
import vn.crewlink.support.AbstractIntegrationTest;

/**
 * Truy vết dòng lương: kỳ lương thật (bảng công đã chốt, log, đơn, điều chỉnh, công thức) → khóa kỳ → đồ thị truy vết → API "Vì sao?" và truy vấn ngược.
 * Chỉ kiểm khóa tham chiếu: không số tiền nào được lưu trong Neo4j.
 */
@SuppressWarnings("unchecked")
class PayslipLineageIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID EMPLOYEE_ROLE = UUID.fromString("00000000-0000-0000-0001-000000000004");
	private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	private static final int YEAR = 2026, MONTH = 8;
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired Driver neo4j;
	@Autowired ApplicationEventPublisher publisher;
	@Autowired TransactionTemplate transactions;
	@Autowired PayrollLineageQuery payrollLineage;
	private UUID tenant, employee, other, shift, user, salaryId, employeeRateId, employerRateId, snapshotId, voidedPunch, voidId, manualEntryId, manualPunch, leaveId;
	private String hrToken, selfToken, otherToken;
	private final List<UUID> punchIds = new ArrayList<>();
	private final List<LocalDate> workDays = new ArrayList<>();

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); other = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "LIN-" + tenant);
		for (UUID e : List.of(employee, other))
			jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", e, tenant, "L" + e.toString().substring(0, 6), LocalDate.of(2024, 1, 1));
		for (String code : new String[] {"PAYROLL_READ", "PAYROLL_CONFIGURE", "PAYROLL_RUN", "PAYROLL_LOCK", "PAYSLIP_VIEW", "ATTENDANCE_CONFIGURE", "ATTENDANCE_READ", "GRAPH_RECONCILE", "GRAPH_LINEAGE_QUERY", "GRAPH_LINEAGE_SELF"}) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code, code.startsWith("GRAPH") ? "graph" : code.startsWith("ATTENDANCE") ? "attendance" : "payroll");
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
			if (code.equals("GRAPH_LINEAGE_SELF")) jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", EMPLOYEE_ROLE, permission);
		}
		hrToken = login(HR, null, "COMPANY", tenant);
		selfToken = login(EMPLOYEE_ROLE, employee, "SELF", employee);
		otherToken = login(EMPLOYEE_ROLE, other, "SELF", other);
		user = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);
		salaryId = UUID.randomUUID();
		jdbc.update("INSERT INTO salary_records (id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, created_at, updated_at) VALUES (?, ?, ?, 10400000, 500000, 'VND', ?, now(), now())",
				salaryId, tenant, employee, LocalDate.of(2025, 1, 1));
		var created = rest.postForEntity("/api/attendance/tenants/" + tenant + "/shifts", auth(hrToken, Map.of("code", "HC", "name", "Hành chính", "mode", "FIXED",
				"shiftStart", "08:00:00", "shiftEnd", "17:00:00", "breakMinutes", 60, "toleranceMinutes", 5)), Map.class);
		assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		shift = UUID.fromString((String) created.getBody().get("id"));
		seedAttendanceMonth();
		employeeRateId = UUID.randomUUID(); employerRateId = UUID.randomUUID();
		for (var entry : Map.of("SOCIAL_INSURANCE_EMPLOYEE_RATE", employeeRateId, "SOCIAL_INSURANCE_EMPLOYER_RATE", employerRateId).entrySet())
			jdbc.update("INSERT INTO legal_parameter_versions (id, tenant_id, code, value, unit, effective_from, legal_reference, source_url) VALUES (?, ?, ?, 8::numeric, 'PERCENT', ?, 'Luật', 'https://example.test')",
					entry.getValue(), tenant, entry.getKey(), LocalDate.of(2025, 1, 1));
	}
	private String login(UUID role, UUID linkedEmployee, String scopeType, UUID scopeId) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), linkedEmployee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, ?, ?, ?)", UUID.randomUUID(), id, role, scopeType, scopeId, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); if (jwt != null) h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }
	private Instant at(LocalDate day, String time) { return day.atTime(java.time.LocalTime.parse(time)).atZone(ZONE).toInstant(); }
	private UUID punch(LocalDate day, String time, String direction, String source) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punches (id, tenant_id, employee_id, source, direction, external_event_id, occurred_at, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())",
				id, tenant, employee, source, direction, id.toString(), java.sql.Timestamp.from(at(day, time)));
		return id;
	}

	/** Tháng 8/2026: 5 ngày làm (có phân ca, log vào/ra, dòng công ngày), một ngày có đơn phép, một log bị hủy, một log nhập tay; rồi chốt tháng. */
	private void seedAttendanceMonth() {
		for (LocalDate d = LocalDate.of(YEAR, MONTH, 3); workDays.size() < 5; d = d.plusDays(1))
			if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY) workDays.add(d);
		for (LocalDate d : workDays) {
			jdbc.update("INSERT INTO attendance_schedules (id, tenant_id, employee_id, shift_pattern_id, work_date, created_at, updated_at) VALUES (?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, employee, shift, d);
			punchIds.add(punch(d, "08:00", "IN", "DEVICE")); punchIds.add(punch(d, "17:00", "OUT", "DEVICE"));
			jdbc.update("INSERT INTO attendance_daily (id, tenant_id, employee_id, work_date, shift_pattern_id, day_type, status, work_code, worked_minutes, calc_version, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, ?, 'WORKDAY', 'PRESENT', 'X', 480, 1, now(), now())", UUID.randomUUID(), tenant, employee, d, shift);
		}
		LocalDate day1 = workDays.get(1), day2 = workDays.get(2);
		voidedPunch = punch(day1, "08:05", "IN", "DEVICE");                          // log nhập nhầm, HR hủy
		voidId = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_punch_voids (id, tenant_id, punch_id, reason, voided_by, created_at, updated_at) VALUES (?, ?, ?, 'nhập nhầm', ?, now(), now())", voidId, tenant, voidedPunch, user);
		manualPunch = punch(day2, "17:30", "OUT", "MANUAL");                         // log HR nhập tay
		manualEntryId = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_manual_entries (id, tenant_id, punch_id, reason, created_by, created_at, updated_at) VALUES (?, ?, ?, 'quên chấm', ?, now(), now())", manualEntryId, tenant, manualPunch, user);
		leaveId = UUID.randomUUID();
		jdbc.update("INSERT INTO leave_requests (id, tenant_id, employee_id, kind, start_date, end_date, reason, status) VALUES (?, ?, ?, 'ANNUAL', ?, ?, 'nghỉ phép', 'APPROVED')", leaveId, tenant, employee, workDays.get(3), workDays.get(3));
		UUID closure = UUID.randomUUID(); snapshotId = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_month_closures (id, tenant_id, year, month, closed_by, closed_at, punch_count, created_at, updated_at) VALUES (?, ?, ?, ?, ?, now(), 0, now(), now())", closure, tenant, YEAR, MONTH, user);
		jdbc.update("INSERT INTO attendance_month_lines (id, closure_id, employee_id, worked_minutes, days_present, explanation_days, created_at, updated_at) VALUES (?, ?, ?, ?, 5, 0, now(), now())", snapshotId, closure, employee, 5 * 480);
	}
	private String payroll() { return "/api/payroll/tenants/" + tenant; }
	private String graph() { return "/api/graph/tenants/" + tenant; }
	private UUID lockedRun() {
		assertThat(rest.postForEntity(payroll() + "/components/standard-template", auth(hrToken, Map.of("effectiveFrom", "2025-01-01")), Object.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var run = rest.postForEntity(payroll() + "/runs", auth(hrToken, Map.of("year", YEAR, "month", MONTH)), Map.class);
		assertThat(run.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(run.getBody().get("errorCount")).isEqualTo(0);
		UUID runId = UUID.fromString((String) run.getBody().get("id"));
		assertThat(rest.postForEntity(payroll() + "/runs/" + runId + "/lock", auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		return runId;
	}
	private List<Map<String, Object>> lines(UUID runId) {
		var detail = rest.exchange(payroll() + "/runs/" + runId + "/payslips/" + employee, HttpMethod.GET, auth(hrToken, null), Map.class).getBody();
		return (List<Map<String, Object>>) detail.get("lines");
	}
	private Map<String, Object> lineage(String token, Object lineId, String suffix) {
		var r = rest.exchange(graph() + suffix.replace("{id}", String.valueOf(lineId)), HttpMethod.GET, auth(token, null), Map.class);
		assertThat(r.getStatusCode()).as("%s", r.getBody()).isEqualTo(HttpStatus.OK);
		return r.getBody();
	}
	private long count(String cypher, Map<String, Object> params) {
		try (var session = neo4j.session()) { return session.run(cypher, params).single().get(0).asLong(); }
	}
	private void walk(Map<String, Object> node, List<Map<String, Object>> out) {
		out.add(node);
		for (Object child : (List<Object>) node.get("children")) walk((Map<String, Object>) child, out);
	}
	private List<Map<String, Object>> nodesOf(Map<String, Object> lineage) { List<Map<String, Object>> all = new ArrayList<>(); walk((Map<String, Object>) lineage.get("tree"), all); return all; }
	private Set<String> idsOf(List<Map<String, Object>> nodes, String kind) {
		Set<String> ids = new HashSet<>(); nodes.stream().filter(n -> kind.equals(n.get("kind"))).forEach(n -> ids.add((String) n.get("id"))); return ids;
	}
	private void awaitBuilt(UUID runId, int lines) {
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (:PayslipLine {tenantId: $t})-[:IN_RUN]->(:PayrollRun {id: $r}) RETURN count(*)", Map.of("t", tenant.toString(), "r", runId.toString()))).isEqualTo(lines));
	}

	@Test void everyLockedLineTracesToItsFormulaAndAttendanceLinesTraceToTheOriginalLogsAndRequests() {
		UUID runId = lockedRun();
		List<Map<String, Object>> lines = lines(runId);
		assertThat(lines).hasSize(8);
		awaitBuilt(runId, 8);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (:TimesheetSnapshot {tenantId: $t})-[:AGGREGATES]->(d:DailyAttendance) RETURN count(d)", Map.of("t", tenant.toString()))).isEqualTo(5));
		int traced = 0, attendanceLines = 0;
		for (Map<String, Object> line : lines) {
			Map<String, Object> lineage = lineage(hrToken, line.get("id"), "/payslip-lines/{id}/lineage");
			List<Map<String, Object>> nodes = nodesOf(lineage);
			assertThat(idsOf(nodes, "FormulaVersion")).as("dòng %s phải truy được về công thức", line.get("componentCode")).hasSize(1);
			assertThat(lineage).containsEntry("componentCode", line.get("componentCode")).containsEntry("formulaVersion", line.get("formulaVersion")).containsEntry("runId", runId.toString());
			Set<String> inputs = ((Map<String, Object>) line.get("inputs")).keySet();
			boolean usesAttendance = inputs.stream().anyMatch(k -> Set.of("cong_thuc_te", "gio_ot_thuong", "gio_ot_nghi", "gio_ot_le", "gio_dem", "ngay_nghi_huong_luong").contains(k));
			if (!usesAttendance) { traced++; continue; }
			attendanceLines++;
			assertThat(idsOf(nodes, "TimesheetSnapshot")).containsExactly(snapshotId.toString());
			assertThat(idsOf(nodes, "DailyAttendance")).hasSize(5);
			Set<String> punches = idsOf(nodes, "PunchLog");
			assertThat(punches).containsAll(punchIds.stream().map(UUID::toString).toList()).contains(manualPunch.toString()).doesNotContain(voidedPunch.toString());
			assertThat(idsOf(nodes, "Request")).containsExactly(leaveId.toString());
			assertThat(idsOf(nodes, "Roster")).hasSize(5);
			traced++;
		}
		assertThat(traced).isEqualTo(8);                                            // 100% dòng lương của kỳ đã khóa truy được
		assertThat(attendanceLines).isGreaterThanOrEqualTo(4);
		// depth giới hạn độ sâu: 1 = chỉ công thức + bảng công; 2 thêm ngày công; 3 thêm log/đơn/phân ca.
		Object lineId = lines.getFirst().get("id");
		assertThat(idsOf(nodesOf(lineage(hrToken, lineId, "/payslip-lines/{id}/lineage?depth=1")), "DailyAttendance")).isEmpty();
		var depth2 = nodesOf(lineage(hrToken, lineId, "/payslip-lines/{id}/lineage?depth=2"));
		assertThat(idsOf(depth2, "DailyAttendance")).hasSize(5);
		assertThat(idsOf(depth2, "PunchLog")).isEmpty();
	}

	@Test void linesTraceToTheSalaryRecordAndLegalParametersTheyUsed() {
		UUID runId = lockedRun();
		List<Map<String, Object>> lines = lines(runId);
		awaitBuilt(runId, 8);
		int salaryLines = 0, employeeRateLines = 0, employerRateLines = 0;
		for (Map<String, Object> line : lines) {
			Set<String> variables = ((Map<String, Object>) line.get("inputs")).keySet();
			var nodes = nodesOf(lineage(hrToken, line.get("id"), "/payslip-lines/{id}/lineage?depth=1"));
			boolean usesSalary = variables.contains("luong_cb") || variables.contains("phu_cap");
			assertThat(idsOf(nodes, "SalaryRecord")).as("dòng %s", line.get("componentCode")).isEqualTo(usesSalary ? Set.of(salaryId.toString()) : Set.of());
			Set<String> legal = idsOf(nodes, "LegalParameter");
			Set<String> expected = new HashSet<>();
			if (variables.contains("tl_bhxh_nv")) expected.add(employeeRateId.toString());
			if (variables.contains("tl_bhxh_dn")) expected.add(employerRateId.toString());
			assertThat(legal).as("dòng %s", line.get("componentCode")).isEqualTo(expected);
			if (usesSalary) {
				salaryLines++;
				var salary = nodes.stream().filter(n -> n.get("kind").equals("SalaryRecord")).findFirst().orElseThrow();
				Map<String, Object> detail = (Map<String, Object>) salary.get("detail");
				assertThat(detail).containsEntry("effectiveFrom", "2025-01-01").doesNotContainKeys("baseSalary", "allowance", "amount", "value");
				assertThat((List<String>) detail.get("variables")).isNotEmpty().allMatch(v -> variables.contains(v));
			}
			if (variables.contains("tl_bhxh_nv")) {
				employeeRateLines++;
				var param = nodes.stream().filter(n -> n.get("kind").equals("LegalParameter")).findFirst().orElseThrow();
				assertThat((Map<String, Object>) param.get("detail")).containsEntry("code", "SOCIAL_INSURANCE_EMPLOYEE_RATE").containsEntry("variables", List.of("tl_bhxh_nv")).doesNotContainKey("value");
			}
			if (variables.contains("tl_bhxh_dn")) employerRateLines++;
		}
		assertThat(salaryLines).isGreaterThanOrEqualTo(3);
		assertThat(employeeRateLines).isEqualTo(1);
		assertThat(employerRateLines).isEqualTo(1);
		// Hồ sơ đã ghi lúc tính: đổi hồ sơ lương sau khóa kỳ không làm đổi bằng chứng.
		assertThat(jdbc.queryForObject("SELECT count(DISTINCT ref_id) FROM payroll_payslip_line_inputs i JOIN payroll_payslip_lines l ON l.id = i.line_id WHERE ref_type = 'SALARY_RECORD' AND l.component_code = 'luong_theo_cong'", Long.class)).isEqualTo(1L);
	}

	@Test void inputsOfRunsLockedBeforeRecordingAreDerivedFromTheRecordsEffectiveAtPeriodEnd() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		var recorded = payrollLineage.lines(tenant, runId).lines();
		assertThat(recorded).anyMatch(l -> !l.inputs().isEmpty()).flatExtracting(PayrollLineageQuery.Line::inputs).allMatch(i -> i.origin().equals(PayrollLineageQuery.RECORDED));
		jdbc.update("DELETE FROM payroll_payslip_line_inputs WHERE line_id IN (SELECT l.id FROM payroll_payslip_lines l JOIN payroll_payslips p ON p.id = l.payslip_id WHERE p.run_id = ?)", runId);
		var derived = payrollLineage.lines(tenant, runId).lines();
		assertThat(derived).flatExtracting(PayrollLineageQuery.Line::inputs).isNotEmpty().allMatch(i -> i.origin().equals(PayrollLineageQuery.DERIVED));
		java.util.function.Function<List<PayrollLineageQuery.Line>, Set<String>> keys = ls -> {
			Set<String> out = new HashSet<>();
			ls.forEach(l -> l.inputs().forEach(i -> out.add(l.lineId() + "|" + i.type() + "|" + i.id() + "|" + i.variable())));
			return out;
		};
		assertThat(keys.apply(derived)).isEqualTo(keys.apply(recorded));          // cùng khóa tham chiếu dù chỉ khác nhãn ghi lại/suy ra
	}

	@Test void adjustmentsAreSettledInTheLockingRunAndTheReverseQueryFindsTheRunAndItsLines() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (a:Adjustment {tenantId: $t})-[:SETTLED_IN]->(:PayrollRun {id: $r}) RETURN count(a)", Map.of("t", tenant.toString(), "r", runId.toString()))).isEqualTo(2));
		for (UUID adjustment : List.of(voidId, manualEntryId)) {
			Map<String, Object> affected = lineage(hrToken, null, "/attendance/affected-runs?adjustmentId=" + adjustment);
			List<Map<String, Object>> runs = (List<Map<String, Object>>) affected.get("runs");
			assertThat(runs).hasSize(1);
			assertThat(runs.getFirst()).containsEntry("runId", runId.toString()).containsEntry("year", YEAR).containsEntry("month", MONTH);
			assertThat((List<?>) runs.getFirst().get("lineIds")).isNotEmpty().allMatch(id -> lines(runId).stream().anyMatch(l -> l.get("id").equals(id)));
		}
		// Theo ngày công: ngày trong tháng đã quyết toán → kỳ lương; ngày ở tháng chưa có kỳ khóa → rỗng.
		var day = lineage(hrToken, null, "/attendance/affected-runs?employeeId=" + employee + "&date=" + workDays.get(1));
		assertThat((List<?>) day.get("runs")).hasSize(1);
		var later = lineage(hrToken, null, "/attendance/affected-runs?employeeId=" + employee + "&date=2026-09-10");
		assertThat((List<?>) later.get("runs")).isEmpty();
	}

	@Test void onlyReferenceKeysAndLabelsAreStoredNeverMoneyOrInputValues() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (:Adjustment {tenantId: $t}) RETURN count(*)", Map.of("t", tenant.toString()))).isEqualTo(2));
		Map<String, Set<String>> allowed = Map.of(
				"PayrollRun", Set.of("tenantId", "id", "year", "month"),
				"PayslipLine", Set.of("tenantId", "id", "employeeId", "componentCode", "formulaVersion"),
				"TimesheetSnapshot", Set.of("tenantId", "id", "employeeId", "year", "month"),
				"DailyAttendance", Set.of("tenantId", "id", "employeeId", "workDate", "origin"),
				"PunchLog", Set.of("tenantId", "id", "direction", "source", "occurredAt"),
				"Request", Set.of("tenantId", "id", "kind"),
				"Roster", Set.of("tenantId", "id", "workDate"),
				"Adjustment", Set.of("tenantId", "id", "kind", "punchId"),
				"SalaryRecord", Set.of("tenantId", "id", "effectiveFrom"),
				"LegalParameter", Set.of("tenantId", "id", "code", "effectiveFrom"));
		try (var session = neo4j.session()) {
			for (var entry : allowed.entrySet()) {
				var keys = session.run("MATCH (n:" + entry.getKey() + " {tenantId: $t}) UNWIND keys(n) AS k RETURN DISTINCT k", Map.of("t", tenant.toString())).list(r -> r.get("k").asString());
				assertThat(keys).as("thuộc tính của %s", entry.getKey()).isNotEmpty().isSubsetOf(entry.getValue());
			}
			// Cạnh USES_INPUT chỉ mang tên biến và nhãn nguồn, không có giá trị.
			assertThat(session.run("MATCH (:PayslipLine {tenantId: $t})-[r:USES_INPUT]->() UNWIND keys(r) AS k RETURN DISTINCT k", Map.of("t", tenant.toString())).list(r -> r.get("k").asString()))
					.isNotEmpty().isSubsetOf(Set.of("variable", "origin"));
			// Ngày công của tháng seed (chốt bằng JDBC, không qua engine) được backfill nên mang nhãn "suy ra", không phải "ghi lại".
			assertThat(session.run("MATCH (d:DailyAttendance {tenantId: $t}) RETURN DISTINCT d.origin AS o", Map.of("t", tenant.toString())).list(r -> r.get("o").asString())).containsExactly("DERIVED");
			// Không cạnh truy vết nào mang thuộc tính (đặc biệt không có giá trị).
			assertThat(session.run("MATCH (:PayslipLine {tenantId: $t})-[r:IN_RUN|USES_FORMULA|FROM_SNAPSHOT]->() WHERE size(keys(r)) > 0 RETURN count(r)", Map.of("t", tenant.toString())).single().get(0).asLong()).isZero();
			// Không có giá trị số thực (số tiền/số phút lẻ) ở bất kỳ nút truy vết nào: chỉ có số nguyên year/month/formulaVersion.
			assertThat(session.run("""
					MATCH (n {tenantId: $t}) WHERE (n:PayrollRun OR n:PayslipLine OR n:TimesheetSnapshot OR n:DailyAttendance OR n:PunchLog OR n:Request OR n:Roster OR n:Adjustment OR n:SalaryRecord OR n:LegalParameter)
					UNWIND keys(n) AS k WITH n, k WHERE n[k] IS :: FLOAT RETURN count(*)
					""", Map.of("t", tenant.toString())).single().get(0).asLong()).isZero();
		}
	}

	@Test void ownerSeesWhyOfOwnLineButNotOthersAndErrorsAreReported() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		Object lineId = lines(runId).getFirst().get("id");
		var own = rest.exchange(graph() + "/me/payslip-lines/" + lineId + "/lineage", HttpMethod.GET, auth(selfToken, null), Map.class);
		assertThat(own.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(own.getBody()).containsEntry("employeeId", employee.toString());
		assertThat(rest.exchange(graph() + "/me/payslip-lines/" + lineId + "/lineage", HttpMethod.GET, auth(otherToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/payslip-lines/" + lineId + "/lineage", HttpMethod.GET, auth(selfToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/payslip-lines/" + lineId + "/lineage", HttpMethod.GET, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(graph() + "/payslip-lines/" + UUID.randomUUID() + "/lineage", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(rest.exchange(graph() + "/payslip-lines/" + lineId + "/lineage?depth=0", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/payslip-lines/" + lineId + "/lineage?depth=4", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/attendance/affected-runs", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(graph() + "/attendance/affected-runs?adjustmentId=" + UUID.randomUUID(), HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}

	@Test void reconciliationRebuildsLineageOfLockedRunsMissingFromTheGraphAndThenReportsNoDrift() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (d:DailyAttendance {tenantId: $t}) RETURN count(d)", Map.of("t", tenant.toString()))).isEqualTo(5));
		// Mô phỏng kỳ khóa trước khi có tính năng truy vết: không có nút truy vết nào trong đồ thị.
		try (var session = neo4j.session()) {
			session.run("MATCH (n {tenantId: $t}) WHERE n:PayslipLine OR n:PayrollRun OR n:TimesheetSnapshot OR n:DailyAttendance OR n:PunchLog OR n:Request OR n:Roster OR n:Adjustment DETACH DELETE n",
					Map.of("t", tenant.toString())).consume();
		}
		Object lineId = lines(runId).getFirst().get("id");
		assertThat(rest.exchange(graph() + "/payslip-lines/" + lineId + "/lineage", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		var repaired = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(hrToken, null), Map.class);
		assertThat(repaired.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(((Number) repaired.getBody().get("driftBefore")).intValue()).isGreaterThanOrEqualTo(8);   // thiếu 8 dòng lương
		assertThat(repaired.getBody()).containsEntry("rebuiltRuns", 1);
		for (Map<String, Object> line : lines(runId)) {
			List<Map<String, Object>> nodes = nodesOf(lineage(hrToken, line.get("id"), "/payslip-lines/{id}/lineage"));
			assertThat(idsOf(nodes, "FormulaVersion")).hasSize(1);
		}
		var nodes = nodesOf(lineage(hrToken, lines(runId).getFirst().get("id"), "/payslip-lines/{id}/lineage"));
		assertThat(idsOf(nodes, "PunchLog")).containsAll(punchIds.stream().map(UUID::toString).toList());
		var clean = rest.exchange("/api/graph/reconcile?tenantId=" + tenant, HttpMethod.POST, auth(hrToken, null), Map.class);
		assertThat(((Number) clean.getBody().get("driftBefore")).intValue()).isZero();
		assertThat(clean.getBody()).containsEntry("rebuiltRuns", 0);
	}

	@Test void replayingTheLockEventKeepsTheLineageGraphUnchanged() {
		UUID runId = lockedRun();
		awaitBuilt(runId, 8);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (d:DailyAttendance {tenantId: $t}) RETURN count(d)", Map.of("t", tenant.toString()))).isEqualTo(5));
		// USES_FORMULA được nối khi cả hai bên (dòng lương và phiên bản công thức) đã có, theo thứ tự nào cũng được.
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (:PayslipLine {tenantId: $t})-[r:USES_FORMULA]->() RETURN count(r)", Map.of("t", tenant.toString()))).isEqualTo(8));
		long nodes = count("MATCH (n {tenantId: $t}) WHERE n:PayslipLine OR n:DailyAttendance OR n:PunchLog OR n:Request OR n:Roster OR n:Adjustment OR n:TimesheetSnapshot RETURN count(n)", Map.of("t", tenant.toString()));
		long edges = count("MATCH (a {tenantId: $t})-[r]->() WHERE a:PayslipLine OR a:DailyAttendance OR a:Adjustment OR a:TimesheetSnapshot RETURN count(r)", Map.of("t", tenant.toString()));
		for (int i = 0; i < 2; i++) transactions.executeWithoutResult(s -> publisher.publishEvent(new PayrollRunLocked(tenant, runId, YEAR, MONTH, Set.of(employee))));
		await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
			assertThat(count("MATCH (n {tenantId: $t}) WHERE n:PayslipLine OR n:DailyAttendance OR n:PunchLog OR n:Request OR n:Roster OR n:Adjustment OR n:TimesheetSnapshot RETURN count(n)", Map.of("t", tenant.toString()))).isEqualTo(nodes);
			assertThat(count("MATCH (a {tenantId: $t})-[r]->() WHERE a:PayslipLine OR a:DailyAttendance OR a:Adjustment OR a:TimesheetSnapshot RETURN count(r)", Map.of("t", tenant.toString()))).isEqualTo(edges);
		});
	}

	@Test void tracingALineStaysUnderHalfASecondOnARealisticLockedMonth() {
		// 300 nhân viên × 30 ngày × (2 log + 1 phân ca + 0,3 đơn) ≈ 30.000 nút nguồn quanh một dòng lương cần truy vết.
		String t = tenant.toString(), line = UUID.randomUUID().toString(), snapshot = UUID.randomUUID().toString();
		try (var session = neo4j.session()) {
			String runId = UUID.randomUUID().toString();
			session.run("CREATE (:PayrollRun {tenantId: $t, id: $run, year: 2026, month: 8, ghost: $t})", Map.of("t", t, "run", runId)).consume();
			for (int e = 1; e <= 300; e++) // theo từng nhân viên để mỗi transaction nhỏ
				session.run("""
						MATCH (r:PayrollRun {tenantId: $t, id: $run})
						CREATE (s:TimesheetSnapshot {tenantId: $t, id: CASE WHEN $e = 1 THEN $snapshot ELSE randomUUID() END, employeeId: $employee, year: 2026, month: 8, ghost: $t})
						CREATE (pl:PayslipLine {tenantId: $t, id: CASE WHEN $e = 1 THEN $line ELSE randomUUID() END, employeeId: $employee, componentCode: 'luong_theo_cong', formulaVersion: 1, ghost: $t})
						CREATE (pl)-[:IN_RUN]->(r) CREATE (pl)-[:FROM_SNAPSHOT]->(s)
						WITH s UNWIND range(1, 30) AS d
						CREATE (x:DailyAttendance {tenantId: $t, id: randomUUID(), employeeId: $employee, workDate: '2026-08-' + toString(d), ghost: $t})
						CREATE (s)-[:AGGREGATES]->(x)
						CREATE (p1:PunchLog {tenantId: $t, id: randomUUID(), direction: 'IN', source: 'DEVICE', occurredAt: 'x', ghost: $t}) CREATE (x)-[:DERIVED_FROM]->(p1)
						CREATE (p2:PunchLog {tenantId: $t, id: randomUUID(), direction: 'OUT', source: 'DEVICE', occurredAt: 'y', ghost: $t}) CREATE (x)-[:DERIVED_FROM]->(p2)
						CREATE (ro:Roster {tenantId: $t, id: randomUUID(), workDate: 'z', ghost: $t}) CREATE (x)-[:DERIVED_FROM]->(ro)
						""", Map.of("t", t, "run", runId, "e", e, "employee", UUID.randomUUID().toString(), "snapshot", snapshot, "line", line)).consume();
		}
		try {
			assertThat(count("MATCH (n {ghost: $t}) RETURN count(n)", Map.of("t", t))).isGreaterThan(36_000);
			for (int i = 0; i < 5; i++) rest.exchange(graph() + "/payslip-lines/" + line + "/lineage", HttpMethod.GET, auth(hrToken, null), Map.class);
			List<Long> millis = new ArrayList<>();
			for (int i = 0; i < 30; i++) {
				long start = System.nanoTime();
				var r = rest.exchange(graph() + "/payslip-lines/" + line + "/lineage", HttpMethod.GET, auth(hrToken, null), Map.class);
				millis.add((System.nanoTime() - start) / 1_000_000);
				assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
			}
			assertThat(nodesOf(rest.exchange(graph() + "/payslip-lines/" + line + "/lineage", HttpMethod.GET, auth(hrToken, null), Map.class).getBody()).size()).isGreaterThan(30 * 4);
			Collections.sort(millis);
			assertThat(millis.get((int) Math.ceil(millis.size() * 0.95) - 1)).as("p95 (ms) truy vết một dòng, mọi mẫu: %s", millis).isLessThanOrEqualTo(500);
		}
		finally {
			try (var session = neo4j.session()) {
				long deleted;
				do { deleted = session.run("MATCH (n {ghost: $t}) WITH n LIMIT 10000 DETACH DELETE n RETURN count(*)", Map.of("t", t)).single().get(0).asLong(); } while (deleted > 0);
			}
		}
	}

	/** Kỳ tính xong nhưng khóa bằng SQL thẳng (như kỳ khóa trước khi có tính năng): không phát PayrollRunLocked nên đồ thị không có gì. */
	private UUID runLockedBySql() {
		assertThat(rest.postForEntity(payroll() + "/components/standard-template", auth(hrToken, Map.of("effectiveFrom", "2025-01-01")), Object.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		var run = rest.postForEntity(payroll() + "/runs", auth(hrToken, Map.of("year", YEAR, "month", MONTH)), Map.class);
		assertThat(run.getStatusCode()).isEqualTo(HttpStatus.OK);
		UUID runId = UUID.fromString((String) run.getBody().get("id"));
		jdbc.update("UPDATE payroll_runs SET status = 'LOCKED', locked_by = ?, locked_at = now() WHERE id = ?", user, runId);
		// Công thức được chiếu bất đồng bộ khi tạo thành phần; chờ có đủ để phân biệt "chưa chiếu xong" với "thật sự thiếu công thức".
		int versions = jdbc.queryForObject("SELECT count(*) FROM payroll_component_versions WHERE tenant_id = ?", Integer.class, tenant);
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count("MATCH (v:FormulaVersion {tenantId: $t}) RETURN count(v)", Map.of("t", tenant.toString()))).isEqualTo(versions));
		return runId;
	}
	private String backfillUrl(int maxRuns) { return graph() + "/lineage-backfill?maxRuns=" + maxRuns; }

	@Test void backfillBuildsTheLineageOfARunLockedBeforeDeploymentTracesEveryLineAndRerunsDoNotDuplicate() {
		UUID runId = runLockedBySql();
		assertThat(count("MATCH (n:PayrollRun {tenantId: $t}) RETURN count(n)", Map.of("t", tenant.toString()))).isZero();
		var report = rest.exchange(backfillUrl(10), HttpMethod.POST, auth(hrToken, null), Map.class);
		assertThat(report.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(report.getBody()).containsEntry("lockedRuns", 1).containsEntry("pendingBefore", 1).containsEntry("rebuiltRuns", 1).containsEntry("skippedRuns", 0)
				.containsEntry("lines", 8).containsEntry("untraceableLines", 0).containsEntry("remainingRuns", 0);
		var progress = rest.exchange(graph() + "/lineage-backfill", HttpMethod.GET, auth(hrToken, null), Map.class);
		assertThat(progress.getBody()).containsEntry("state", "DONE").containsEntry("totalRuns", 1).containsEntry("doneRuns", 1);
		for (Map<String, Object> line : lines(runId)) {
			List<Map<String, Object>> nodes = nodesOf(lineage(hrToken, line.get("id"), "/payslip-lines/{id}/lineage"));
			assertThat(idsOf(nodes, "FormulaVersion")).as("dòng %s", line.get("componentCode")).hasSize(1);
		}
		var nodes = nodesOf(lineage(hrToken, lines(runId).getFirst().get("id"), "/payslip-lines/{id}/lineage"));
		assertThat(idsOf(nodes, "PunchLog")).containsAll(punchIds.stream().map(UUID::toString).toList());
		String all = "MATCH (n {tenantId: $t}) WHERE n:PayslipLine OR n:PayrollRun OR n:DailyAttendance OR n:PunchLog OR n:Request OR n:Roster OR n:Adjustment OR n:TimesheetSnapshot RETURN count(n)";
		String edges = "MATCH (a {tenantId: $t})-[r]->() WHERE a:PayslipLine OR a:DailyAttendance OR a:Adjustment OR a:TimesheetSnapshot RETURN count(r)";
		long nodeCount = count(all, Map.of("t", tenant.toString())), edgeCount = count(edges, Map.of("t", tenant.toString()));
		var again = rest.exchange(backfillUrl(10), HttpMethod.POST, auth(hrToken, null), Map.class);
		assertThat(again.getBody()).containsEntry("pendingBefore", 0).containsEntry("rebuiltRuns", 0).containsEntry("remainingRuns", 0);
		assertThat(count(all, Map.of("t", tenant.toString()))).isEqualTo(nodeCount);
		assertThat(count(edges, Map.of("t", tenant.toString()))).isEqualTo(edgeCount);
		// Dựng lại cưỡng bức (đồ thị mất một phần) cũng không nhân đôi.
		try (var session = neo4j.session()) { session.run("MATCH (n:PunchLog {tenantId: $t}) DETACH DELETE n", Map.of("t", tenant.toString())).consume(); }
		transactions.executeWithoutResult(s -> publisher.publishEvent(new PayrollRunLocked(tenant, runId, YEAR, MONTH, Set.of(employee))));
		await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(count(all, Map.of("t", tenant.toString()))).isEqualTo(nodeCount));
		assertThat(count(edges, Map.of("t", tenant.toString()))).isEqualTo(edgeCount);
	}

	@Test void backfillSkipsRunsWhoseAttendanceMonthIsNotClosedAndReportsThem() {
		UUID runId = runLockedBySql();
		jdbc.update("DELETE FROM attendance_month_lines WHERE id = ?", snapshotId);
		jdbc.update("DELETE FROM attendance_month_closures WHERE tenant_id = ? AND year = ? AND month = ?", tenant, YEAR, MONTH);
		var report = rest.exchange(backfillUrl(10), HttpMethod.POST, auth(hrToken, null), Map.class);
		assertThat(report.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(report.getBody()).containsEntry("rebuiltRuns", 0).containsEntry("skippedRuns", 1).containsEntry("remainingRuns", 1);
		assertThat(((List<Map<String, Object>>) report.getBody().get("runs")).getFirst()).containsEntry("runId", runId.toString()).containsEntry("outcome", "MONTH_NOT_CLOSED");
		assertThat(count("MATCH (n:PayrollRun {tenantId: $t}) RETURN count(n)", Map.of("t", tenant.toString()))).isZero();
	}

	@Test void backfillRejectsBadInputAndUnauthorizedCallers() {
		assertThat(rest.exchange(backfillUrl(0), HttpMethod.POST, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(backfillUrl(10), HttpMethod.POST, auth(null, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.exchange(backfillUrl(10), HttpMethod.POST, auth(selfToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(graph() + "/lineage-backfill", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
	}
}
