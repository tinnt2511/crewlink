package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.organization.OrganizationQuery;
import vn.crewlink.payroll.PayrollSettings;
import vn.crewlink.platform.SettingService;

/**
 * Báo cáo chi phí lương (XS-04) và BHXH (XS-05) từ phiếu lương của một kỳ.
 * Gom theo điều động hiệu lực tại ngày cuối kỳ, cùng quy ước với bảng công, nên số liệu không đổi khi nhân viên chuyển đơn vị sau đó.
 */
@Service
@Transactional(readOnly = true)
class PayrollReportService {
	record CostRow(String key, String label, int employees, BigDecimal gross, BigDecimal deductions, BigDecimal net,
			BigDecimal employerInsurance, BigDecimal totalCost) {}
	record CostReport(UUID runId, int year, int month, String runStatus, int payslips, int skippedErrors,
			List<CostRow> byOrgUnit, List<CostRow> byWorkSite, CostRow total) {}
	record BhxhRow(UUID employeeId, String code, String fullName, BigDecimal salaryBase, BigDecimal employeeAmount,
			BigDecimal employerAmount, BigDecimal total) {}
	record BhxhReport(UUID runId, int year, int month, String runStatus, List<BhxhRow> rows, BigDecimal employeeTotal,
			BigDecimal employerTotal, BigDecimal total, List<String> warnings) {}

	private static final String NONE = "none";
	private final PayrollRunRepository runs;
	private final PayslipRepository payslips;
	private final PayslipLineRepository lines;
	private final EmployeeQuery employees;
	private final OrganizationQuery organizations;
	private final SettingService settings;
	PayrollReportService(PayrollRunRepository runs, PayslipRepository payslips, PayslipLineRepository lines,
			EmployeeQuery employees, OrganizationQuery organizations, SettingService settings) {
		this.runs = runs; this.payslips = payslips; this.lines = lines; this.employees = employees;
		this.organizations = organizations; this.settings = settings;
	}

	PayrollRun run(UUID tenantId, UUID runId) {
		return runs.findByIdAndTenantId(runId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy kỳ lương: " + runId));
	}

	CostReport cost(UUID tenantId, UUID runId) {
		PayrollRun run = run(tenantId, runId);
		List<Payslip> all = payslips.findByRunId(runId);
		List<Payslip> ok = all.stream().filter(p -> "OK".equals(p.getStatus())).toList();
		String employerCode = settings.getTenantSetting(tenantId, PayrollSettings.BHXH_EMPLOYER_COMPONENT);
		Map<UUID, BigDecimal> employer = componentValues(ok, employerCode);
		LocalDate end = YearMonth.of(run.getYear(), run.getMonth()).atEndOfMonth();
		Map<UUID, EmployeeQuery.Assignment> placed = employees.assignmentsAt(tenantId, end);
		Map<String, Acc> units = new LinkedHashMap<>(), sites = new LinkedHashMap<>();
		Acc total = new Acc("total", "Tổng cộng");
		for (Payslip p : ok) {
			var a = placed.get(p.getEmployeeId());
			BigDecimal er = employer.getOrDefault(p.getEmployeeId(), BigDecimal.ZERO);
			String unitKey = a == null ? NONE : a.orgUnitId().toString(), siteKey = a == null || a.workSiteId() == null ? NONE : a.workSiteId().toString();
			units.computeIfAbsent(unitKey, k -> new Acc(k, a == null ? "Chưa có điều động" : orElse(organizations.unitNameAt(a.orgUnitId(), end), "Đơn vị không xác định"))).add(p, er);
			sites.computeIfAbsent(siteKey, k -> new Acc(k, siteKey.equals(NONE) ? "Không gắn công trình" : orElse(organizations.workSiteName(a.workSiteId()), k))).add(p, er);
			total.add(p, er);
		}
		return new CostReport(runId, run.getYear(), run.getMonth(), run.getStatus(), ok.size(), all.size() - ok.size(),
				sorted(units), sorted(sites), total.row());
	}

	BhxhReport bhxh(UUID tenantId, UUID runId) {
		PayrollRun run = run(tenantId, runId);
		List<Payslip> ok = payslips.findByRunId(runId).stream().filter(p -> "OK".equals(p.getStatus())).toList();
		String empCode = settings.getTenantSetting(tenantId, PayrollSettings.BHXH_EMPLOYEE_COMPONENT);
		String erCode = settings.getTenantSetting(tenantId, PayrollSettings.BHXH_EMPLOYER_COMPONENT);
		Map<UUID, UUID> slipToEmployee = ok.stream().collect(Collectors.toMap(Payslip::getId, Payslip::getEmployeeId));
		Map<UUID, BigDecimal> base = new HashMap<>(), emp = new HashMap<>(), er = new HashMap<>();
		List<String> warnings = new ArrayList<>();
		for (PayslipLine l : lines.findByPayslipIdIn(slipToEmployee.keySet())) {
			UUID e = slipToEmployee.get(l.getPayslipId());
			if (l.getComponentCode().equals(empCode)) {
				emp.put(e, l.getValue());
				// Mức đóng lấy từ biến lương cơ bản mà công thức đã dùng; công thức không dùng biến này thì để trống thay vì đoán.
				String b = l.getInputs() == null ? null : l.getInputs().get("luong_cb");
				if (b != null) try { base.put(e, new BigDecimal(b)); } catch (NumberFormatException ignored) { }
			} else if (l.getComponentCode().equals(erCode)) er.put(e, l.getValue());
		}
		if (emp.isEmpty() && er.isEmpty()) warnings.add("Kỳ lương không có thành phần '" + empCode + "' hoặc '" + erCode
				+ "'. Kiểm tra cấu hình mã thành phần BHXH trong cài đặt công ty.");
		Map<UUID, EmployeeQuery.Summary> names = employees.summaries(slipToEmployee.values()).stream().collect(Collectors.toMap(EmployeeQuery.Summary::id, Function.identity()));
		List<BhxhRow> rows = new ArrayList<>();
		BigDecimal te = BigDecimal.ZERO, tr = BigDecimal.ZERO;
		for (UUID e : slipToEmployee.values()) {
			BigDecimal a = emp.getOrDefault(e, BigDecimal.ZERO), b = er.getOrDefault(e, BigDecimal.ZERO);
			if (a.signum() == 0 && b.signum() == 0) continue;
			var n = names.get(e);
			rows.add(new BhxhRow(e, n == null ? "" : n.code(), n == null ? "" : n.fullName(), base.get(e), a, b, a.add(b)));
			te = te.add(a); tr = tr.add(b);
		}
		rows.sort(Comparator.comparing(BhxhRow::code));
		return new BhxhReport(runId, run.getYear(), run.getMonth(), run.getStatus(), rows, te, tr, te.add(tr), warnings);
	}

	private Map<UUID, BigDecimal> componentValues(List<Payslip> slips, String code) {
		Map<UUID, UUID> slipToEmployee = slips.stream().collect(Collectors.toMap(Payslip::getId, Payslip::getEmployeeId));
		Map<UUID, BigDecimal> result = new HashMap<>();
		for (PayslipLine l : lines.findByPayslipIdIn(slipToEmployee.keySet()))
			if (l.getComponentCode().equals(code)) result.put(slipToEmployee.get(l.getPayslipId()), l.getValue());
		return result;
	}
	private static String orElse(String value, String fallback) { return value == null ? fallback : value; }
	private static List<CostRow> sorted(Map<String, Acc> accs) {
		return accs.values().stream().map(Acc::row).sorted(Comparator.comparing(CostRow::label)).toList();
	}

	private static final class Acc {
		final String key, label;
		int employees;
		BigDecimal gross = BigDecimal.ZERO, deductions = BigDecimal.ZERO, net = BigDecimal.ZERO, employer = BigDecimal.ZERO;
		Acc(String key, String label) { this.key = key; this.label = label; }
		void add(Payslip p, BigDecimal er) {
			employees++; gross = gross.add(p.getGross()); deductions = deductions.add(p.getDeductions()); net = net.add(p.getNet()); employer = employer.add(er);
		}
		/** Tổng chi phí doanh nghiệp = tổng thu nhập (trước khấu trừ) + phần BHXH doanh nghiệp đóng. */
		CostRow row() { return new CostRow(key, label, employees, gross, deductions, net, employer, gross.add(employer).setScale(2, RoundingMode.HALF_UP)); }
	}
}
