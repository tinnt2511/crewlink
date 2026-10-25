package vn.crewlink.leave;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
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
import vn.crewlink.platform.SettingService;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyTargetTypes;
import vn.crewlink.policy.PolicyTypes;
import vn.crewlink.support.AbstractIntegrationTest;

/** Issue #87: quỹ phép đọc chính sách LEAVE theo cấp; khóa vắng thì rơi về tham số tenant. */
class LeavePolicyIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final LocalDate START = LocalDate.of(2020, 1, 1);
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired SettingService settings;
	@Autowired PolicyQuery policies;
	private UUID tenant, unit, teamEmployee, loneEmployee, personal;
	private String token;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); unit = UUID.randomUUID(); teamEmployee = UUID.randomUUID(); loneEmployee = UUID.randomUUID(); personal = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, 'Công ty')", tenant, "LP-" + tenant);
		UUID other = UUID.randomUUID();
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'U')", unit, tenant);
		jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, 'V')", other, tenant);
		for (UUID u : new UUID[] { unit, other })
			jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, parent_id, name, effective_from) VALUES (?, ?, NULL, 'Đơn vị', ?)", UUID.randomUUID(), u, START);
		employee(teamEmployee, "E1", unit); employee(loneEmployee, "E2", other); employee(personal, "E3", unit);
		for (String code : new String[] { "LEAVE_READ" }) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'leave') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ? ON CONFLICT DO NOTHING", HR, code);
		}
		UUID user = UUID.randomUUID();
		String phone = "09" + Math.abs(user.getLeastSignificantBits() % 100000000L);
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", user, phone, passwords.encode("Pass@123"), teamEmployee);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), user, HR, tenant, LocalDate.now().minusDays(1));
		token = (String) rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class).getBody().get("accessToken");
		settings.setTenantSetting(tenant, LeaveSettings.ANNUAL_DAYS, 10);
	}
	private void employee(UUID id, String code, UUID orgUnit) {
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, status) VALUES (?, ?, ?, 'NV', ?, 'ACTIVE')", id, tenant, code, START);
		UUID level = UUID.randomUUID(), position = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'NV', 1)", level, "LV-" + level);
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'Thường', 5)", position, orgUnit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, assignment_type, effective_from) VALUES (?, ?, ?, ?, 'PRIMARY', ?)", UUID.randomUUID(), id, orgUnit, position, START);
	}
	private void policy(String json, String targetType, UUID target) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO policies (id, tenant_id, type, name, value, created_at, updated_at) VALUES (?, ?, 'LEAVE', ?, ?::jsonb, now(), now())", id, tenant, "P-" + id, json);
		jdbc.update("INSERT INTO policy_assignments (id, tenant_id, policy_id, policy_type, target_type, target_id, effective_from, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 'LEAVE', ?, ?, ?, now(), now())", UUID.randomUUID(), tenant, id, targetType, target, START);
	}
	private HttpEntity<Void> auth() { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(token); return new HttpEntity<>(h); }
	@SuppressWarnings("unchecked") private Map<String, Object> balance(UUID employee) {
		var r = rest.exchange("/api/leave/tenants/" + tenant + "/employees/" + employee + "/balance?year=" + LocalDate.now().getYear(), HttpMethod.GET, auth(), Map.class);
		assertThat(r.getStatusCode()).isEqualTo(HttpStatus.OK);
		return r.getBody();
	}

	@Test void annualQuotaFollowsPolicyLevelThenTenantSetting() {
		assertThat(balance(teamEmployee).get("annualDays")).isEqualTo(10); // chưa có chính sách: tham số tenant
		policy("{\"annualDays\": 12, \"seniorityYearsPerBonus\": 0}", PolicyTargetTypes.TENANT, tenant);
		assertThat(balance(teamEmployee).get("annualDays")).isEqualTo(12);
		policy("{\"annualDays\": 15}", PolicyTargetTypes.ORG_UNIT, unit);
		assertThat(balance(teamEmployee).get("annualDays")).isEqualTo(15);
		assertThat(balance(loneEmployee).get("annualDays")).isEqualTo(12); // đơn vị khác chỉ có chính sách công ty
		policy("{\"annualDays\": 20}", PolicyTargetTypes.EMPLOYEE, personal);
		assertThat(balance(personal).get("annualDays")).isEqualTo(20);
		assertThat(balance(teamEmployee).get("annualDays")).isEqualTo(15);
		// Mọi con số khớp PolicyQuery.resolve
		for (UUID e : new UUID[] { teamEmployee, loneEmployee, personal })
			assertThat(balance(e).get("annualDays")).isEqualTo(((Number) policies.resolve(tenant, e, PolicyTypes.LEAVE, LocalDate.now()).orElseThrow().value().get("annualDays")).intValue());
	}

	@Test void keyMissingFromPolicyFallsBackToTenantSetting() {
		policy("{\"seniorityYearsPerBonus\": 2}", PolicyTargetTypes.TENANT, tenant);
		Map<String, Object> b = balance(teamEmployee);
		assertThat(b.get("annualDays")).isEqualTo(10); // không có annualDays trong chính sách
		assertThat(b.get("seniorityDays")).isEqualTo((int) (java.time.temporal.ChronoUnit.YEARS.between(START, LocalDate.of(LocalDate.now().getYear(), 1, 1)) / 2));
	}

	@Test void invalidPolicyValueIsRejectedNotSilentlyUsed() {
		policy("{\"annualDays\": -3}", PolicyTargetTypes.TENANT, tenant);
		assertThat(rest.exchange("/api/leave/tenants/" + tenant + "/employees/" + teamEmployee + "/balance?year=" + LocalDate.now().getYear(), HttpMethod.GET, auth(), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(rest.exchange("/api/leave/tenants/" + tenant + "/employees/" + teamEmployee + "/balance?year=2026", HttpMethod.GET, HttpEntity.EMPTY, Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
