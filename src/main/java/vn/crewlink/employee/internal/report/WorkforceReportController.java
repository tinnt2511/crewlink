package vn.crewlink.employee.internal.report;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.employee.EmployeePermissions;
import vn.crewlink.iam.DataScopeService;

@RestController
@RequestMapping("/api/employees/tenants/{tenantId}/reports")
class WorkforceReportController {
	private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
	private final WorkforceReportService reports;
	private final DataScopeService scopes;
	WorkforceReportController(WorkforceReportService reports, DataScopeService scopes) { this.reports = reports; this.scopes = scopes; }

	@GetMapping("/workforce")
	@PreAuthorize("hasAuthority('EMPLOYEE_REPORT')")
	WorkforceReportService.Report workforce(@PathVariable UUID tenantId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
		scopes.requireCompany(EmployeePermissions.EMPLOYEE_REPORT, tenantId);
		return reports.report(tenantId, from, to);
	}

	@GetMapping("/workforce/export")
	@PreAuthorize("hasAuthority('EMPLOYEE_REPORT')")
	ResponseEntity<byte[]> export(@PathVariable UUID tenantId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) throws IOException {
		scopes.requireCompany(EmployeePermissions.EMPLOYEE_REPORT, tenantId);
		var r = reports.report(tenantId, from, to);
		try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
			Sheet summary = wb.createSheet("Tổng quan");
			String[][] rows = { { "Từ ngày", from.toString() }, { "Đến ngày", to.toString() }, { "Quân số đầu kỳ", "" + r.headcountStart() },
					{ "Tuyển mới", "" + r.hires() }, { "Nghỉ việc", "" + r.terminations() }, { "Quân số cuối kỳ", "" + r.headcountEnd() },
					{ "Tỷ lệ nghỉ việc (%)", r.turnoverPercent().toPlainString() } };
			for (int i = 0; i < rows.length; i++) { Row row = summary.createRow(i); row.createCell(0).setCellValue(rows[i][0]); row.createCell(1).setCellValue(rows[i][1]); }
			Sheet months = wb.createSheet("Biến động theo tháng");
			header(months, "Tháng", "Tuyển mới", "Nghỉ việc", "Quân số cuối tháng");
			int i = 1;
			for (var m : r.months()) { Row row = months.createRow(i++); row.createCell(0).setCellValue(m.month()); row.createCell(1).setCellValue(m.hires()); row.createCell(2).setCellValue(m.terminations()); row.createCell(3).setCellValue(m.headcountEnd()); }
			counts(wb.createSheet("Theo đơn vị"), "Đơn vị", r.byOrgUnit());
			counts(wb.createSheet("Theo cấp bậc"), "Cấp bậc", r.byJobLevel());
			counts(wb.createSheet("Theo thâm niên"), "Thâm niên", r.bySeniority());
			wb.write(out);
			return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("bao-cao-nhan-su.xlsx").build().toString())
					.contentType(MediaType.parseMediaType(XLSX)).body(out.toByteArray());
		}
	}

	private static void header(Sheet sheet, String... titles) {
		Row row = sheet.createRow(0);
		for (int c = 0; c < titles.length; c++) row.createCell(c).setCellValue(titles[c]);
	}
	private static void counts(Sheet sheet, String title, java.util.List<WorkforceReportService.CountRow> data) {
		header(sheet, title, "Quân số");
		int i = 1;
		for (var d : data) { Row row = sheet.createRow(i++); row.createCell(0).setCellValue(d.label()); row.createCell(1).setCellValue(d.headcount()); }
	}
}
