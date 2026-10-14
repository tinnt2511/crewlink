package vn.crewlink.payroll.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.payroll.PayrollPermissions;

@RestController
@RequestMapping("/api/payroll/tenants/{tenantId}/runs/{runId}")
class PayrollReportController {
	private final PayrollReportService reports;
	private final BankFileService bankFiles;
	private final PayrollAccess access;
	PayrollReportController(PayrollReportService reports, BankFileService bankFiles, PayrollAccess access) {
		this.reports = reports; this.bankFiles = bankFiles; this.access = access;
	}

	@GetMapping("/reports/cost")
	@PreAuthorize("hasAuthority('PAYROLL_REPORT')")
	PayrollReportService.CostReport cost(@PathVariable UUID tenantId, @PathVariable UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_REPORT, tenantId);
		return reports.cost(tenantId, runId);
	}

	@GetMapping("/reports/cost/export")
	@PreAuthorize("hasAuthority('PAYROLL_REPORT')")
	ResponseEntity<byte[]> costExport(@PathVariable UUID tenantId, @PathVariable UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_REPORT, tenantId);
		var r = reports.cost(tenantId, runId);
		List<String> headers = List.of("Nhóm", "Đơn vị / công trình", "Số NV", "Thu nhập", "Khấu trừ", "Thực lĩnh", "BHXH doanh nghiệp", "Tổng chi phí");
		List<List<Object>> rows = new java.util.ArrayList<>();
		for (var x : r.byOrgUnit()) rows.add(costRow("Đơn vị", x));
		for (var x : r.byWorkSite()) rows.add(costRow("Công trình", x));
		rows.add(costRow("Tổng", r.total()));
		return PayrollExports.download(PayrollExports.xlsx("Chi phí lương", headers, rows), String.format("chi-phi-luong-%d-%02d.xlsx", r.year(), r.month()), false);
	}

	@GetMapping("/reports/bhxh")
	@PreAuthorize("hasAuthority('PAYROLL_REPORT')")
	PayrollReportService.BhxhReport bhxh(@PathVariable UUID tenantId, @PathVariable UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_REPORT, tenantId);
		return reports.bhxh(tenantId, runId);
	}

	@GetMapping("/reports/bhxh/export")
	@PreAuthorize("hasAuthority('PAYROLL_REPORT')")
	ResponseEntity<byte[]> bhxhExport(@PathVariable UUID tenantId, @PathVariable UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_REPORT, tenantId);
		var r = reports.bhxh(tenantId, runId);
		List<String> headers = List.of("STT", "Mã NV", "Họ tên", "Mức lương đóng", "NLĐ đóng", "Doanh nghiệp đóng", "Tổng");
		List<List<Object>> rows = new java.util.ArrayList<>();
		int i = 1;
		for (var x : r.rows()) rows.add(java.util.Arrays.asList(i++, x.code(), x.fullName(), x.salaryBase(), x.employeeAmount(), x.employerAmount(), x.total()));
		rows.add(java.util.Arrays.asList("", "", "Tổng cộng", null, r.employeeTotal(), r.employerTotal(), r.total()));
		return PayrollExports.download(PayrollExports.xlsx("BHXH", headers, rows), String.format("bhxh-%d-%02d.xlsx", r.year(), r.month()), false);
	}

	/** Xem trước danh sách chi và người bị loại; không chứa số tài khoản nhưng cùng quyền xuất vì cho biết ai có/không có tài khoản. */
	@GetMapping("/bank-file/preview")
	@PreAuthorize("hasAuthority('PAYROLL_EXPORT')")
	BankFileService.Preview preview(@PathVariable UUID tenantId, @PathVariable UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_EXPORT, tenantId);
		return bankFiles.preview(tenantId, runId);
	}

	@GetMapping("/bank-file")
	@PreAuthorize("hasAuthority('PAYROLL_EXPORT')")
	ResponseEntity<byte[]> bankFile(@PathVariable UUID tenantId, @PathVariable UUID runId, @RequestParam(defaultValue = "xlsx") String format) {
		access.requireCompany(PayrollPermissions.PAYROLL_EXPORT, tenantId);
		boolean csv = switch (format.toLowerCase()) {
			case "csv" -> true;
			case "xlsx" -> false;
			default -> throw new IllegalArgumentException("format chỉ nhận xlsx hoặc csv");
		};
		return PayrollExports.download(bankFiles.export(tenantId, runId, csv), bankFiles.filename(tenantId, runId, csv), csv);
	}

	private static List<Object> costRow(String group, PayrollReportService.CostRow x) {
		return java.util.Arrays.asList(group, x.label(), x.employees(), x.gross(), x.deductions(), x.net(), x.employerInsurance(), x.totalCost());
	}
}
