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
import vn.crewlink.support.AbstractIntegrationTest;

class PayrollIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final String[] PERMISSIONS = { PayrollPermissions.PAYROLL_READ, PayrollPermissions.PAYROLL_CONFIGURE,
			PayrollPermissions.PAYROLL_RUN, PayrollPermissions.PAYROLL_LOCK, PayrollPermissions.PAYSLIP_VIEW };
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	private UUID tenant, employee, noSalaryEmployee;
	private String token, selfToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); employee = UUID.randomUUID(); noSalaryEmployee = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "PAY-" + tenant, "Payroll Co");
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, 'E1', 'Nguyễn A', ?)", employee, tenant, LocalDate.of(2024, 1, 1));
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at) VALUES (?, ?, 'E2', 'Trần B', ?)", noSalaryEmployee, tenant, LocalDate.of(2024, 1, 1));
		for (String code : PERMISSIONS) {
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'payroll') ON CONFLICT (code) DO NOTHING", UUID.randomUUID(), code, code);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", HR, permission);
		}
		token = login(employee);
		selfToken = login(noSalaryEmployee);
		jdbc.update("INSERT INTO salary_records (id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, created_at, updated_at) "
				+ "VALUES (?, ?, ?, 10400000, 500000, 'VND', ?, now(), now())", UUID.randomUUID(), tenant, employee, LocalDate.of(2025, 1, 1));
	}
	private String login(UUID employeeId) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, HR, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(T body) { return auth(token, body); }
	private <T> HttpEntity<T> auth(String jwt, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(jwt); return new HttpEntity<>(body, headers);
	}
	private String base() { return "/api/payroll/tenants/" + tenant; }
	private void closeMonth(int year, int month, int days, int explained) {
		UUID closure = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_month_closures (id, tenant_id, year, month, closed_by, closed_at, punch_count, created_at, updated_at) "
				+ "SELECT ?, ?, ?, ?, id, now(), 0, now(), now() FROM users LIMIT 1", closure, tenant, year, month);
		jdbc.update("INSERT INTO attendance_month_lines (id, closure_id, employee_id, worked_minutes, days_present, explanation_days, created_at, updated_at) "
				+ "VALUES (?, ?, ?, ?, ?, ?, now(), now())", UUID.randomUUID(), closure, employee, days * 480, days, explained);
	}
	private void legalRate(String code, String percent) {
		jdbc.update("INSERT INTO legal_parameter_versions (id, tenant_id, code, value, unit, effective_from, legal_reference, source_url) "
				+ "VALUES (?, ?, ?, ?::numeric, 'PERCENT', ?, 'Luật BHXH', 'https://example.test')", UUID.randomUUID(), tenant, code, percent, LocalDate.of(2025, 1, 1));
	}
	private Map<String, Object> run(int year, int month) {
		var response = rest.exchange(base() + "/runs", HttpMethod.POST, auth(Map.of("year", year, "month", month)), new ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return response.getBody();
	}
	private List<Map<String, Object>> payslips(Object runId) {
		return rest.exchange(base() + "/runs/" + runId + "/payslips", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
	}

	@Test void validatesFormulasAndRejectsUnknownVariablesAndCycles() {
		var bad = rest.postForEntity(base() + "/components", auth(Map.of("code", "x1", "name", "X", "kind", "EARNING", "formula", "luong_cb +", "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var unknown = rest.postForEntity(base() + "/components", auth(Map.of("code", "x1", "name", "X", "kind", "EARNING", "formula", "bien_la * 2", "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var shadow = rest.postForEntity(base() + "/components", auth(Map.of("code", "luong_cb", "name", "X", "kind", "EARNING", "formula", "1", "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(shadow.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var a = rest.postForEntity(base() + "/components", auth(Map.of("code", "a1", "name", "A", "kind", "EARNING", "formula", "luong_cb", "effectiveFrom", "2025-01-01")), Map.class);
		assertThat(a.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		rest.postForEntity(base() + "/components", auth(Map.of("code", "b1", "name", "B", "kind", "EARNING", "formula", "a1 + 1", "effectiveFrom", "2025-01-01")), Map.class);
		var cycle = rest.postForEntity(base() + "/components/" + a.getBody().get("id") + "/versions", auth(Map.of("formula", "b1 + 1", "effectiveFrom", "2025-06-01")), Map.class);
		assertThat(cycle.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat((String) cycle.getBody().get("detail")).contains("vòng");
	}

	@Test void runsExplainablePayrollFromLockedTimesheetAndLocksPeriod() {
		var early = rest.postForEntity(base() + "/runs", auth(Map.of("year", 2026, "month", 8)), Map.class);
		assertThat(early.getStatusCode()).isEqualTo(HttpStatus.CONFLICT); // chưa chốt công
		closeMonth(2026, 8, 24, 1);
		var noComponents = rest.postForEntity(base() + "/runs", auth(Map.of("year", 2026, "month", 8)), Map.class);
		assertThat(noComponents.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.postForEntity(base() + "/components/standard-template", auth(Map.of("effectiveFrom", "2025-01-01")), Object.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(rest.postForEntity(base() + "/components/standard-template", auth(Map.of("effectiveFrom", "2025-01-01")), Object.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		// Thiếu tham số pháp lý: phiếu lỗi, không được khóa kỳ.
		Map<String, Object> failing = run(2026, 8);
		assertThat(failing.get("errorCount")).isEqualTo(1);
		assertThat(rest.postForEntity(base() + "/runs/" + failing.get("id") + "/lock", auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

		legalRate("SOCIAL_INSURANCE_EMPLOYEE_RATE", "8");
		legalRate("SOCIAL_INSURANCE_EMPLOYER_RATE", "17.5");
		Map<String, Object> aug = run(2026, 8);
		assertThat(aug.get("id")).isEqualTo(failing.get("id")); // tính lại cùng một kỳ nháp
		assertThat(aug.get("errorCount")).isEqualTo(0);
		assertThat(aug.get("employeeCount")).isEqualTo(1);
		assertThat((List<?>) aug.get("warnings")).anyMatch(w -> w.toString().contains("chưa có hồ sơ lương"));
		// 10.400.000 / 26 × (24 + 1 công) = 10.000.000; + phụ cấp 500.000; − BHXH 8% × 10.400.000 = 832.000
		assertThat(new BigDecimal(aug.get("totalNet").toString())).isEqualByComparingTo("9668000");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM payroll_payslips WHERE run_id = ?", Integer.class, UUID.fromString((String) aug.get("id")))).isEqualTo(1);

		var detail = rest.exchange(base() + "/runs/" + aug.get("id") + "/payslips/" + employee, HttpMethod.GET, auth(null), new ParameterizedTypeReference<Map<String, Object>>() {}).getBody();
		@SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) detail.get("lines");
		assertThat(lines).extracting(l -> l.get("componentCode")).containsExactly("luong_theo_cong", "phu_cap_co_dinh", "ot_ngay_thuong", "ot_ngay_nghi", "ot_ngay_le", "phu_cap_ca_dem", "bhxh_nguoi_lao_dong", "bhxh_doanh_nghiep");
		assertThat(lines.get(0).get("formula")).isEqualTo("luong_cb / cong_chuan * (cong_thuc_te + ngay_nghi_huong_luong)");
		assertThat(lines.get(0).get("inputs")).isEqualTo(Map.of("luong_cb", "10400000.00", "cong_chuan", "26", "cong_thuc_te", "25", "ngay_nghi_huong_luong", "0.00"));

		// Kỳ nháp có thể đổi công thức rồi tính lại; phiên bản mới có hiệu lực từ tháng 9 nên tháng 8 giữ version 1.
		List<Map<String, Object>> comps = rest.exchange(base() + "/components", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {}).getBody();
		Object allowanceId = comps.stream().filter(c -> c.get("code").equals("phu_cap_co_dinh")).findFirst().orElseThrow().get("id");
		assertThat(rest.postForEntity(base() + "/components/" + allowanceId + "/versions", auth(Map.of("formula", "phu_cap * 2", "effectiveFrom", "2026-09-01")), Map.class).getStatusCode()).isEqualTo(HttpStatus.CREATED);
		Map<String, Object> augAgain = run(2026, 8);
		assertThat(new BigDecimal(augAgain.get("totalNet").toString())).isEqualByComparingTo("9668000");

		// OT đã đóng băng trong bảng công đi vào lương: 10.400.000 / (26 × 8) × 2 giờ × 150% = 150.000.
		jdbc.update("UPDATE attendance_month_lines SET ot_weekday_minutes = 120 WHERE employee_id = ?", employee);
		assertThat(new BigDecimal(run(2026, 8).get("totalNet").toString())).isEqualByComparingTo("9818000");
		jdbc.update("UPDATE attendance_month_lines SET ot_weekday_minutes = 0 WHERE employee_id = ?", employee);
		run(2026, 8);

		// Tháng 9 làm ít công hơn: so sánh với tháng 8, vượt ngưỡng 20% thì gắn cờ.
		closeMonth(2026, 9, 12, 0);
		Map<String, Object> sep = run(2026, 9);
		assertThat(sep.get("flaggedCount")).isEqualTo(1);
		Map<String, Object> sepSlip = payslips(sep.get("id")).get(0);
		assertThat(sepSlip.get("flagged")).isEqualTo(true);
		assertThat(new BigDecimal(sepSlip.get("previousNet").toString())).isEqualByComparingTo("9668000");

		// Khóa kỳ tháng 8: bất biến, nhân viên xem được phiếu của chính mình, người khác thì không thấy gì.
		assertThat(rest.postForEntity(base() + "/runs/" + aug.get("id") + "/lock", auth(null), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(rest.postForEntity(base() + "/runs", auth(Map.of("year", 2026, "month", 8)), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		var mine = rest.exchange(base() + "/me/payslips?year=2026", HttpMethod.GET, auth(null), new ParameterizedTypeReference<List<Map<String, Object>>>() {});
		assertThat(mine.getBody()).hasSize(1); // chỉ kỳ đã khóa
		var others = rest.exchange(base() + "/me/payslips?year=2026", HttpMethod.GET, auth(selfToken, null), new ParameterizedTypeReference<List<Map<String, Object>>>() {});
		assertThat(others.getBody()).isEmpty();
		assertThat(rest.exchange(base() + "/runs", HttpMethod.GET, HttpEntity.EMPTY, Object.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
	}
}
