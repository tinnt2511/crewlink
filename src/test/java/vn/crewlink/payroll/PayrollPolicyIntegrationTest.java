package vn.crewlink.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.policy.PolicyTargetTypes;
import vn.crewlink.policy.PolicyTypes;
import vn.crewlink.support.AbstractIntegrationTest;

/** Issue #87: engine lương đọc chính sách theo cấp (nguồn Postgres) và ghi nguồn gốc vào phiếu; đối chiếu 100% với PolicyQuery. */
class PayrollPolicyIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final String[] PERMISSIONS = { PayrollPermissions.PAYROLL_READ, PayrollPermissions.PAYROLL_CONFIGURE,
			PayrollPermissions.PAYROLL_RUN, PayrollPermissions.PAYROLL_LOCK, PayrollPermissions.PAYSLIP_VIEW };
	private static final LocalDate START = LocalDate.of(2025, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired PolicyQuery policies;
	private UUID tenant, parentUnit, teamUnit, subUnit, otherUnit, position;
	private UUID inTeam, inSub, inOther, personal, holder;
	private String token;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); parentUnit = UUID.randomUUID(); teamUnit = UUID.randomUUID(); subUnit = UUID.randomUUID(); otherUnit = UUID.randomUUID();
		position = UUID.randomUUID();
		inTeam = UUID.randomUUID(); inSub = UUID.randomUUID(); inOther = UUID.randomUUID(); personal = UUID.randomUUID(); holder = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "PP-" + tenant, "Policy Co");
		unit(parentUnit, "PARENT", null); unit(teamUnit, "TEAM", parentUnit); unit(subUnit, "SUB", teamUnit); unit(otherUnit, "OTHER", null);
		UUID level = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thợ', 5)", position, otherUnit, level);
		employee(inTeam, "E1", teamUnit, null); employee(inSub, "E2", subUnit, null); employee(inOther, "E3", otherUnit, null);
		employee(personal, "E4", teamUnit, null); employee(holder, "E5", otherUnit, position);
		for (String code : PERMISSIONS) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'payroll') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ? ON CONFLICT DO NOTHING", HR, code);
		}
		token = login(inTeam);
	}
	private void unit(UUID id, String code, UUID parent) {
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", id, tenant, code);
		jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, ?, ?, ?)", UUID.randomUUID(), id, parent, code, START);
	}
	private UUID plainPosition(UUID unit) {
		UUID level = UUID.randomUUID(), plain = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thường', 5)", plain, unit, level);
		return plain;
	}
	private void employee(UUID id, String code, UUID unit, UUID pos) {
		if (pos == null) pos = plainPosition(unit);
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, ?, ?, 'ACTIVE')", id, tenant, code, "NV " + code, START);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)",
				UUID.randomUUID(), id, unit, pos, START);
		jdbc.update("INSERT INTO salary_records (id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 10000000, 0, 'VND', ?, now(), now())", UUID.randomUUID(), tenant, id, START);
	}
	private String login(UUID employeeId) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, HR, tenant, LocalDate.now().minusDays(1));
		return (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(body, h); }
	private String base() { return "/api/payroll/tenants/" + tenant; }
	private UUID policy(String type, String name, String json) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO policies (id, tenant_id, type, name, value, created_at, updated_at) VALUES (?, ?, ?, ?, ?::jsonb, now(), now())", id, tenant, type, name, json);
		return id;
	}
	private void assign(UUID policy, String type, String targetType, UUID target, LocalDate from, LocalDate to) {
		jdbc.update("INSERT INTO policy_assignments (id, tenant_id, policy_id, policy_type, target_type, target_id, effective_from, effective_to, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, policy, type, targetType, target, from, to);
	}
	private void closeMonth(int year, int month) {
		UUID closure = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_month_closures (id, tenant_id, year, month, closed_by, closed_at, punch_count, created_at, updated_at) "
				+ "SELECT ?, ?, ?, ?, id, now(), 0, now(), now() FROM users LIMIT 1", closure, tenant, year, month);
		for (UUID e : List.of(inTeam, inSub, inOther, personal, holder))
			jdbc.update("INSERT INTO attendance_month_lines (id, closure_id, employee_id, worked_minutes, days_present, explanation_days, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 26, 0, now(), now())", UUID.randomUUID(), closure, e, 26 * 480);
	}
	private void component(String code, String formula) {
		var r = rest.postForEntity(base() + "/components", auth(Map.of("code", code, "name", code, "kind", "EARNING", "formula", formula, "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(r.getStatusCode()).isEqualTo(HttpStatus.CREATED);
	}
	private Map<String, Object> run(int year, int month) {
		var r = rest.exchange(base() + "/runs", HttpMethod.POST, auth(Map.of("year", year, "month", month)), new ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
		return r.getBody();
	}
	private Map<String, Object> detail(Object runId, UUID employee) {
		return rest.exchange(base() + "/runs/" + runId + "/payslips/" + employee, HttpMethod.GET, auth(null), new ParameterizedTypeReference<Map<String, Object>>() {}).getBody();
	}
	@SuppressWarnings("unchecked") private static List<Map<String, Object>> list(Map<String, Object> m, String key) { return (List<Map<String, Object>>) m.get(key); }

	@Test void payslipFollowsMostSpecificPolicyAndRecordsItsSource() {
		UUID base = policy(PolicyTypes.OVERTIME, "Chung", "{\"weekdayMultiplier\": 1.5}");
		UUID team = policy(PolicyTypes.OVERTIME, "Tổ", "{\"weekdayMultiplier\": 1.8}");
		UUID role = policy(PolicyTypes.OVERTIME, "Vị trí", "{\"weekdayMultiplier\": 1.2}");
		UUID own = policy(PolicyTypes.OVERTIME, "Cá nhân", "{\"weekdayMultiplier\": 2.0}");
		assign(base, PolicyTypes.OVERTIME, PolicyTargetTypes.TENANT, tenant, START, null);
		assign(team, PolicyTypes.OVERTIME, PolicyTargetTypes.ORG_UNIT, teamUnit, START, null);
		assign(role, PolicyTypes.OVERTIME, PolicyTargetTypes.POSITION, position, START, null);
		assign(own, PolicyTypes.OVERTIME, PolicyTargetTypes.EMPLOYEE, personal, START, null);
		component("ot_cs", "luong_cb * he_so_ot_thuong");
		closeMonth(2026, 3);
		Map<String, Object> run = run(2026, 3);
		assertThat(run.get("errorCount")).isEqualTo(0);

		Object[][] expected = { { inTeam, "ORG_UNIT", 0, "1.8", team }, { inSub, "ORG_UNIT", 1, "1.8", team }, { inOther, "TENANT", 0, "1.5", base },
				{ personal, "EMPLOYEE", 0, "2.0", own }, { holder, "POSITION", 0, "1.2", role } };
		for (Object[] e : expected) {
			Map<String, Object> detail = detail(run.get("id"), (UUID) e[0]);
			Map<String, Object> source = list(detail, "policySources").getFirst();
			assertThat(source.get("policyType")).isEqualTo("OVERTIME");
			assertThat(source.get("level")).isEqualTo(e[1]);
			assertThat(source.get("depth")).isEqualTo(e[2]);
			assertThat(source.get("policyId")).isEqualTo(e[4].toString());
			Map<String, Object> line = list(detail, "lines").getFirst();
			assertThat(new BigDecimal(((Map<String, String>) line.get("inputs")).get("he_so_ot_thuong"))).isEqualByComparingTo((String) e[3]);
			assertThat(new BigDecimal(line.get("value").toString())).isEqualByComparingTo(new BigDecimal("10000000").multiply(new BigDecimal((String) e[3])));
		}
	}

	@Test void batchResolutionMatchesPolicyQueryForEveryEmployeeAndDate() {
		UUID base = policy(PolicyTypes.OVERTIME, "Chung", "{\"weekdayMultiplier\": 1.5}");
		UUID team = policy(PolicyTypes.OVERTIME, "Tổ", "{\"weekdayMultiplier\": 1.8}");
		UUID later = policy(PolicyTypes.OVERTIME, "Tổ mới", "{\"weekdayMultiplier\": 1.9}");
		UUID role = policy(PolicyTypes.OVERTIME, "Vị trí", "{\"weekdayMultiplier\": 1.2}");
		UUID own = policy(PolicyTypes.OVERTIME, "Cá nhân", "{\"weekdayMultiplier\": 2.0}");
		assign(base, PolicyTypes.OVERTIME, PolicyTargetTypes.TENANT, tenant, START, null);
		assign(team, PolicyTypes.OVERTIME, PolicyTargetTypes.ORG_UNIT, teamUnit, START, LocalDate.of(2026, 1, 1));
		assign(later, PolicyTypes.OVERTIME, PolicyTargetTypes.ORG_UNIT, teamUnit, LocalDate.of(2026, 1, 1), null);
		assign(role, PolicyTypes.OVERTIME, PolicyTargetTypes.POSITION, position, START, null);
		assign(own, PolicyTypes.OVERTIME, PolicyTargetTypes.EMPLOYEE, personal, LocalDate.of(2025, 6, 1), LocalDate.of(2025, 9, 1));
		List<UUID> all = List.of(inTeam, inSub, inOther, personal, holder);
		int compared = 0;
		for (LocalDate date : List.of(LocalDate.of(2025, 3, 1), START, LocalDate.of(2025, 6, 1), LocalDate.of(2025, 8, 31), LocalDate.of(2025, 9, 1), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 5, 31))) {
			Map<UUID, PolicyResolution> batch = policies.resolveAll(tenant, all, PolicyTypes.OVERTIME, date);
			for (UUID e : all) {
				var single = policies.resolve(tenant, e, PolicyTypes.OVERTIME, date);
				assertThat(batch.get(e)).as("%s @ %s", e, date).isEqualTo(single.orElse(null));
				compared++;
			}
		}
		assertThat(compared).isEqualTo(35);
	}

	@Test void missingPolicyFailsOnlyThatPayslipWithClearMessage() {
		UUID allowance = policy(PolicyTypes.ALLOWANCE, "Phụ cấp tổ", "{\"amount\": 300000}");
		assign(allowance, PolicyTypes.ALLOWANCE, PolicyTargetTypes.ORG_UNIT, otherUnit, START, null);
		component("pc_cs", "luong_cb + phu_cap_chinh_sach");
		closeMonth(2026, 3);
		Map<String, Object> run = run(2026, 3);
		assertThat(run.get("errorCount")).isEqualTo(3); // chỉ nhân viên thuộc đơn vị khác có chính sách ALLOWANCE
		assertThat(run.get("employeeCount")).isEqualTo(5);
		Map<String, Object> ok = detail(run.get("id"), inOther);
		assertThat(new BigDecimal(list(ok, "lines").getFirst().get("value").toString())).isEqualByComparingTo("10300000");
		var rows = rest.exchange(base() + "/runs/" + run.get("id") + "/payslips", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(rows.stream().filter(r -> "ERROR".equals(r.get("status"))).map(r -> (String) r.get("errorMessage")).toList())
				.allSatisfy(m -> assertThat(m).contains("chính sách ALLOWANCE").contains("phu_cap_chinh_sach"));
	}

	@Test void policyVariablesAreListedAndValidatedLikeSystemVariables() {
		var vars = rest.exchange(base() + "/variables", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		assertThat(vars).extracting(v -> v.get("name")).contains("he_so_ot_thuong", "he_so_ot_nghi", "he_so_ot_le", "phu_cap_chinh_sach", "he_so_luong");
		var shadow = rest.postForEntity(base() + "/components", auth(Map.of("code", "he_so_ot_le", "name", "X", "kind", "EARNING", "formula", "1", "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(shadow.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange(base() + "/variables", HttpMethod.GET, HttpEntity.EMPTY, Object.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
