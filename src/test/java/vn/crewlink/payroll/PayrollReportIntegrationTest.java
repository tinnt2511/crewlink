package vn.crewlink.payroll;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.WorkbookFactory;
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
import vn.crewlink.employee.internal.profile.NationalIdCipher;
import vn.crewlink.support.AbstractIntegrationTest;

/** XS-03..05 và file chuyển khoản: số liệu đúng theo phiếu lương, quyền xuất tách khỏi quyền xem, chỉ kỳ đã khóa mới xuất. */
class PayrollReportIntegrationTest extends AbstractIntegrationTest {
	private static final UUID HR = UUID.fromString("00000000-0000-0000-0001-000000000002");
	private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0001-000000000001");
	private static final String[] PERMISSIONS = { PayrollPermissions.PAYROLL_READ, PayrollPermissions.PAYROLL_CONFIGURE,
			PayrollPermissions.PAYROLL_RUN, PayrollPermissions.PAYROLL_LOCK, PayrollPermissions.PAYROLL_REPORT,
			PayrollPermissions.PAYROLL_EXPORT, "EMPLOYEE_REPORT" };
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired NationalIdCipher cipher;
	private UUID tenant, e1, e2, e3, unitA, unitB, site;
	private String hrToken, adminToken;

	@BeforeEach void seed() {
		tenant = UUID.randomUUID(); e1 = UUID.randomUUID(); e2 = UUID.randomUUID(); e3 = UUID.randomUUID();
		unitA = UUID.randomUUID(); unitB = UUID.randomUUID(); site = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, code, name) VALUES (?, ?, ?)", tenant, "RPT-" + tenant, "Report Co");
		for (UUID[] u : new UUID[][] { { unitA }, { unitB } }) {
			jdbc.update("INSERT INTO org_units (id, tenant_id, code) VALUES (?, ?, ?)", u[0], tenant, "U" + u[0].toString().substring(0, 8));
			jdbc.update("INSERT INTO org_unit_versions (id, org_unit_id, name, effective_from) VALUES (?, ?, ?, ?)", UUID.randomUUID(), u[0],
					u[0].equals(unitA) ? "Phòng Kỹ thuật" : "Phòng Kế toán", LocalDate.of(2020, 1, 1));
		}
		jdbc.update("INSERT INTO work_sites (id, tenant_id, name) VALUES (?, ?, 'Công trình Alpha')", site, tenant);
		UUID level = UUID.randomUUID();
		jdbc.update("INSERT INTO job_levels (id, code, name, rank) VALUES (?, ?, 'Nhân viên', 1)", level, "L" + level.toString().substring(0, 8));
		hire(e1, "R1", "Nguyễn Văn Á", LocalDate.of(2020, 3, 1), null, unitA, site, level);
		hire(e2, "R2", "Trần Thị B", LocalDate.of(2024, 5, 1), null, unitB, null, level);
		hire(e3, "R3", "Lê C", LocalDate.of(2024, 1, 1), LocalDate.of(2026, 7, 15), unitB, null, level);
		for (String code : PERMISSIONS) {
			String module = code.equals("EMPLOYEE_REPORT") ? "employee" : "payroll";
			jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, ?) ON CONFLICT (code) DO NOTHING",
					UUID.randomUUID(), code, code, module);
			UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, code);
			for (UUID role : new UUID[] { HR, ADMIN })
				jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", role, permission);
		}
		// HR có quyền báo cáo nhưng không có quyền xuất file chuyển khoản.
		jdbc.update("DELETE FROM role_permissions WHERE role_id = ? AND permission_id = (SELECT id FROM permissions WHERE code = 'PAYROLL_EXPORT')", HR);
		hrToken = login(e1, HR);
		adminToken = login(e2, ADMIN);
		for (UUID e : List.of(e1, e2, e3))
			jdbc.update("INSERT INTO salary_records (id, tenant_id, employee_id, base_salary, allowance, currency, effective_from, created_at, updated_at) "
					+ "VALUES (?, ?, ?, 10400000, 500000, 'VND', ?, now(), now())", UUID.randomUUID(), tenant, e, LocalDate.of(2025, 1, 1));
	}
	private void hire(UUID id, String code, String name, LocalDate hired, LocalDate terminated, UUID unit, UUID workSite, UUID level) {
		jdbc.update("INSERT INTO employees (id, tenant_id, code, full_name, hired_at, terminated_at, status) VALUES (?, ?, ?, ?, ?, ?, ?)",
				id, tenant, code, name, hired, terminated, terminated == null ? "ACTIVE" : "TERMINATED");
		UUID position = UUID.randomUUID();
		jdbc.update("INSERT INTO positions (id, org_unit_id, job_level_id, title, headcount) VALUES (?, ?, ?, 'NV', 10)", position, unit, level);
		jdbc.update("INSERT INTO employee_assignments (id, employee_id, org_unit_id, position_id, work_site_id, assignment_type, is_primary, effective_from) "
				+ "VALUES (?, ?, ?, ?, ?, 'PRIMARY', true, ?)", UUID.randomUUID(), id, unit, position, workSite, hired);
	}
	private String login(UUID employeeId, UUID role) {
		UUID id = UUID.randomUUID();
		String phone = "09" + (10000000L + Math.abs(id.getLeastSignificantBits() % 90000000L));
		jdbc.update("INSERT INTO users (id, phone, password_hash, employee_id, status) VALUES (?, ?, ?, ?, 'ACTIVE')", id, phone, passwords.encode("Pass@123"), employeeId);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, scope_id, valid_from) VALUES (?, ?, ?, 'COMPANY', ?, ?)",
				UUID.randomUUID(), id, role, tenant, LocalDate.now().minusDays(1));
		var response = rest.postForEntity("/api/auth/login", Map.of("phone", phone, "password", "Pass@123"), Map.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		return (String) response.getBody().get("accessToken");
	}
	private <T> HttpEntity<T> auth(String jwt, T body) { HttpHeaders h = new HttpHeaders(); h.setBearerAuth(jwt); return new HttpEntity<>(body, h); }
	private String base() { return "/api/payroll/tenants/" + tenant; }
	private void bankAccount(UUID employee, String number, boolean primary) {
		UUID id = UUID.randomUUID(), enc = UUID.randomUUID();
		jdbc.update("INSERT INTO employee_bank_accounts (id, employee_id, encryption_id, bank_name, bank_code, account_holder_name, account_number_enc, account_number_last4, is_primary) "
				+ "VALUES (?, ?, ?, 'Vietcombank', 'VCB', 'Nguyễn Văn Á', ?, ?, ?)", id, employee, enc, cipher.encrypt(number, enc), number.substring(number.length() - 4), primary);
	}
	private UUID lockedRun() {
		UUID closure = UUID.randomUUID();
		jdbc.update("INSERT INTO attendance_month_closures (id, tenant_id, year, month, closed_by, closed_at, punch_count, created_at, updated_at) "
				+ "SELECT ?, ?, 2026, 8, id, now(), 0, now(), now() FROM users LIMIT 1", closure, tenant);
		for (UUID e : List.of(e1, e2))
			jdbc.update("INSERT INTO attendance_month_lines (id, closure_id, employee_id, worked_minutes, days_present, explanation_days, created_at, updated_at) "
					+ "VALUES (?, ?, ?, ?, 26, 0, now(), now())", UUID.randomUUID(), closure, e, 26 * 480);
		for (String[] rate : new String[][] { { "SOCIAL_INSURANCE_EMPLOYEE_RATE", "8" }, { "SOCIAL_INSURANCE_EMPLOYER_RATE", "17.5" } })
			jdbc.update("INSERT INTO legal_parameter_versions (id, tenant_id, code, value, unit, effective_from, legal_reference, source_url) "
					+ "VALUES (?, ?, ?, ?::numeric, 'PERCENT', ?, 'Luật BHXH', 'https://example.test')", UUID.randomUUID(), tenant, rate[0], rate[1], LocalDate.of(2025, 1, 1));
		rest.postForEntity(base() + "/components/standard-template", auth(hrToken, Map.of("effectiveFrom", "2025-01-01")), Object.class);
		var run = rest.postForEntity(base() + "/runs", auth(hrToken, Map.of("year", 2026, "month", 8)), Map.class).getBody();
		return UUID.fromString((String) run.get("id"));
	}
	private void lock(UUID run) {
		assertThat(rest.postForEntity(base() + "/runs/" + run + "/lock", auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	@Test void costReportGroupsByOrgUnitAndWorkSiteWithEmployerInsurance() {
		UUID run = lockedRun();
		var cost = rest.exchange(base() + "/runs/" + run + "/reports/cost", HttpMethod.GET, auth(hrToken, null), new ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(cost.getStatusCode()).isEqualTo(HttpStatus.OK);
		@SuppressWarnings("unchecked") List<Map<String, Object>> units = (List<Map<String, Object>>) cost.getBody().get("byOrgUnit");
		assertThat(units).extracting(u -> u.get("label")).containsExactly("Phòng Kế toán", "Phòng Kỹ thuật");
		// Mỗi người: 10.400.000 + 500.000 = 10.900.000 thu nhập; BHXH doanh nghiệp 17,5% × 10.400.000 = 1.820.000.
		Map<String, Object> tech = units.stream().filter(u -> u.get("label").equals("Phòng Kỹ thuật")).findFirst().orElseThrow();
		assertThat(tech.get("employees")).isEqualTo(1);
		assertThat(new BigDecimal(tech.get("gross").toString())).isEqualByComparingTo("10900000");
		assertThat(new BigDecimal(tech.get("employerInsurance").toString())).isEqualByComparingTo("1820000");
		assertThat(new BigDecimal(tech.get("totalCost").toString())).isEqualByComparingTo("12720000");
		@SuppressWarnings("unchecked") List<Map<String, Object>> sites = (List<Map<String, Object>>) cost.getBody().get("byWorkSite");
		assertThat(sites).extracting(s -> s.get("label")).containsExactlyInAnyOrder("Công trình Alpha", "Không gắn công trình");
		@SuppressWarnings("unchecked") Map<String, Object> total = (Map<String, Object>) cost.getBody().get("total");
		assertThat(total.get("employees")).isEqualTo(2);
		assertThat(new BigDecimal(total.get("totalCost").toString())).isEqualByComparingTo("25440000");

		var export = rest.exchange(base() + "/runs/" + run + "/reports/cost/export", HttpMethod.GET, auth(hrToken, null), byte[].class);
		assertThat(export.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(export.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)).contains("chi-phi-luong-2026-08.xlsx");
	}

	@Test void bhxhReportListsEmployeeAndEmployerContributions() throws Exception {
		UUID run = lockedRun();
		var report = rest.exchange(base() + "/runs/" + run + "/reports/bhxh", HttpMethod.GET, auth(hrToken, null), new ParameterizedTypeReference<Map<String, Object>>() {}).getBody();
		@SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) report.get("rows");
		assertThat(rows).hasSize(2);
		assertThat(new BigDecimal(rows.get(0).get("salaryBase").toString())).isEqualByComparingTo("10400000");
		assertThat(new BigDecimal(rows.get(0).get("employeeAmount").toString())).isEqualByComparingTo("832000");
		assertThat(new BigDecimal(rows.get(0).get("employerAmount").toString())).isEqualByComparingTo("1820000");
		assertThat(new BigDecimal(report.get("total").toString())).isEqualByComparingTo("5304000");
		var xlsx = rest.exchange(base() + "/runs/" + run + "/reports/bhxh/export", HttpMethod.GET, auth(hrToken, null), byte[].class);
		try (var wb = WorkbookFactory.create(new ByteArrayInputStream(xlsx.getBody()))) {
			assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(4); // tiêu đề + 2 nhân viên + dòng tổng
		}
	}

	@Test void bankFileRequiresLockedRunSeparatePermissionAndSkipsEmployeesWithoutAccount() throws Exception {
		bankAccount(e1, "0123456789012", true);
		UUID run = lockedRun();
		// HR không có PAYROLL_EXPORT; kỳ nháp cũng không được xuất dù là admin.
		assertThat(rest.exchange(base() + "/runs/" + run + "/bank-file", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(rest.exchange(base() + "/runs/" + run + "/bank-file", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		lock(run);

		var preview = rest.exchange(base() + "/runs/" + run + "/bank-file/preview", HttpMethod.GET, auth(adminToken, null), new ParameterizedTypeReference<Map<String, Object>>() {}).getBody();
		assertThat(preview.get("payable")).isEqualTo(1);
		@SuppressWarnings("unchecked") List<Map<String, Object>> excluded = (List<Map<String, Object>>) preview.get("excluded");
		assertThat(excluded).hasSize(1);
		assertThat(excluded.get(0).get("code")).isEqualTo("R2");
		assertThat((String) excluded.get(0).get("reason")).contains("tài khoản");
		assertThat(preview.toString()).doesNotContain("0123456789012");

		var xlsx = rest.exchange(base() + "/runs/" + run + "/bank-file?format=xlsx", HttpMethod.GET, auth(adminToken, null), byte[].class);
		assertThat(xlsx.getStatusCode()).isEqualTo(HttpStatus.OK);
		try (var wb = WorkbookFactory.create(new ByteArrayInputStream(xlsx.getBody()))) {
			var sheet = wb.getSheetAt(0);
			assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(2);
			assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("0123456789012"); // giữ dạng chữ để không mất số 0 đầu
			assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("NGUYEN VAN A");
			assertThat(sheet.getRow(1).getCell(8).getNumericCellValue()).isEqualTo(10068000d); // 10.900.000 − 832.000
			assertThat(sheet.getRow(1).getCell(9).getStringCellValue()).isEqualTo("LUONG THANG 08/2026 R1");
		}
		var csv = rest.exchange(base() + "/runs/" + run + "/bank-file?format=csv", HttpMethod.GET, auth(adminToken, null), byte[].class);
		assertThat(new String(csv.getBody(), StandardCharsets.UTF_8)).contains("\"0123456789012\"").contains("\"10068000\"");
		assertThat(rest.exchange(base() + "/runs/" + run + "/bank-file?format=pdf", HttpMethod.GET, auth(adminToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE aggregate_id = ? AND action = 'EXPORTED'", Integer.class, run)).isEqualTo(2);
	}

	@Test void workforceReportCountsMovementAndStructure() {
		var report = rest.exchange("/api/employees/tenants/" + tenant + "/reports/workforce?from=2026-07-01&to=2026-08-31", HttpMethod.GET,
				auth(hrToken, null), new ParameterizedTypeReference<Map<String, Object>>() {});
		assertThat(report.getStatusCode()).isEqualTo(HttpStatus.OK);
		Map<String, Object> r = report.getBody();
		assertThat(r.get("headcountStart")).isEqualTo(3); // e3 còn làm đến 14/07
		assertThat(r.get("headcountEnd")).isEqualTo(2);
		assertThat(r.get("hires")).isEqualTo(0);
		assertThat(r.get("terminations")).isEqualTo(1);
		@SuppressWarnings("unchecked") List<Map<String, Object>> months = (List<Map<String, Object>>) r.get("months");
		assertThat(months).hasSize(2);
		assertThat(months.get(0).get("terminations")).isEqualTo(1);
		assertThat(months.get(0).get("headcountEnd")).isEqualTo(2);
		@SuppressWarnings("unchecked") List<Map<String, Object>> units = (List<Map<String, Object>>) r.get("byOrgUnit");
		assertThat(units).extracting(u -> u.get("label")).containsExactly("Phòng Kế toán", "Phòng Kỹ thuật");
		assertThat(units).extracting(u -> u.get("headcount")).containsExactly(1, 1);
		@SuppressWarnings("unchecked") List<Map<String, Object>> seniority = (List<Map<String, Object>>) r.get("bySeniority");
		assertThat(seniority).extracting(s -> s.get("headcount")).containsExactly(0, 1, 0, 1); // e2: 2 năm 3 tháng; e1: 6 năm
		assertThat(new BigDecimal(r.get("turnoverPercent").toString())).isEqualByComparingTo("40.00"); // 1 / bình quân 2,5

		assertThat(rest.exchange("/api/employees/tenants/" + tenant + "/reports/workforce?from=2026-08-01&to=2026-07-01", HttpMethod.GET, auth(hrToken, null), Map.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		var export = rest.exchange("/api/employees/tenants/" + tenant + "/reports/workforce/export?from=2026-07-01&to=2026-08-31", HttpMethod.GET, auth(hrToken, null), byte[].class);
		assertThat(export.getStatusCode()).isEqualTo(HttpStatus.OK);
	}
}
