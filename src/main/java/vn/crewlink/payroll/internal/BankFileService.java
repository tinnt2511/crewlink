package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.employee.PayoutAccountQuery;
import vn.crewlink.platform.BusinessConflictException;

/**
 * File chuyển khoản lương theo kỳ đã khóa. Mỗi ngân hàng một mẫu riêng nên đây là mẫu chung (STT, người thụ hưởng,
 * số tài khoản, ngân hàng, số tiền, nội dung) để HR đối chiếu hoặc chỉnh theo mẫu ngân hàng; số tiền làm tròn VND.
 */
@Service
class BankFileService {
	record Line(int no, UUID employeeId, String code, String fullName, String holder, String accountNumber, String bankName,
			String bankCode, String branchName, long amount, String memo) {}
	record Missing(UUID employeeId, String code, String fullName, BigDecimal net, String reason) {}
	record Preview(UUID runId, int year, int month, int payable, long totalAmount, BigDecimal totalNet,
			BigDecimal roundingDifference, List<Missing> excluded) {}
	record Built(List<Line> lines, Preview preview) {}
	static final List<String> HEADERS = List.of("STT", "Mã NV", "Họ tên", "Tên người thụ hưởng", "Số tài khoản", "Ngân hàng", "Mã ngân hàng", "Chi nhánh", "Số tiền (VND)", "Nội dung");

	private final PayrollReportService reports;
	private final PayslipRepository payslips;
	private final EmployeeQuery employees;
	private final PayoutAccountQuery accounts;
	private final AuditTrail audit;
	BankFileService(PayrollReportService reports, PayslipRepository payslips, EmployeeQuery employees, PayoutAccountQuery accounts, AuditTrail audit) {
		this.reports = reports; this.payslips = payslips; this.employees = employees; this.accounts = accounts; this.audit = audit;
	}

	/** Xem trước không giải mã số tài khoản của ai ra ngoài; chỉ cho biết ai bị loại và vì sao. */
	@Transactional(readOnly = true)
	Preview preview(UUID tenantId, UUID runId) { return build(tenantId, runId).preview(); }

	@Transactional
	byte[] export(UUID tenantId, UUID runId, boolean csv) {
		Built built = build(tenantId, runId);
		// Ghi audit trước khi trả file: file chứa số tài khoản nên cần biết ai xuất, kỳ nào, bao nhiêu dòng.
		audit.record(tenantId, AuditEntityTypes.PAYROLL_RUN, runId, AuditActions.EXPORTED, Set.of("bankFile"));
		List<List<Object>> rows = built.lines().stream().<List<Object>>map(l -> List.of(l.no(), l.code(), l.fullName(), l.holder(),
				l.accountNumber(), l.bankName(), l.bankCode() == null ? "" : l.bankCode(), l.branchName() == null ? "" : l.branchName(), l.amount(), l.memo())).toList();
		return csv ? PayrollExports.csv(HEADERS, rows) : PayrollExports.xlsx("Chuyển khoản lương", HEADERS, rows);
	}

	String filename(UUID tenantId, UUID runId, boolean csv) {
		PayrollRun run = reports.run(tenantId, runId);
		return String.format("chuyen-khoan-luong-%d-%02d.%s", run.getYear(), run.getMonth(), csv ? "csv" : "xlsx");
	}

	private Built build(UUID tenantId, UUID runId) {
		PayrollRun run = reports.run(tenantId, runId);
		// Chỉ kỳ đã khóa mới xuất: bản nháp còn đổi được nên không được dùng để chuyển tiền.
		if (!"LOCKED".equals(run.getStatus())) throw new BusinessConflictException("Chỉ xuất file chuyển khoản cho kỳ lương đã khóa");
		List<Payslip> ok = payslips.findByRunId(runId).stream().filter(p -> "OK".equals(p.getStatus())).toList();
		Map<UUID, EmployeeQuery.Summary> names = employees.summaries(ok.stream().map(Payslip::getEmployeeId).toList()).stream()
				.collect(Collectors.toMap(EmployeeQuery.Summary::id, Function.identity()));
		Map<UUID, PayoutAccountQuery.PayoutAccount> accountOf = accounts.primaryAccounts(tenantId, names.keySet());
		List<Line> lines = new ArrayList<>();
		List<Missing> excluded = new ArrayList<>();
		BigDecimal totalNet = BigDecimal.ZERO;
		String period = String.format("%02d/%d", run.getMonth(), run.getYear());
		List<Payslip> ordered = ok.stream().sorted(Comparator.comparing(p -> names.get(p.getEmployeeId()).code())).toList();
		for (Payslip p : ordered) {
			var n = names.get(p.getEmployeeId());
			var acc = accountOf.get(p.getEmployeeId());
			if (p.getNet().signum() <= 0) { excluded.add(new Missing(n.id(), n.code(), n.fullName(), p.getNet(), "Thực lĩnh không dương")); continue; }
			if (acc == null) { excluded.add(new Missing(n.id(), n.code(), n.fullName(), p.getNet(), "Chưa có tài khoản nhận lương chính")); continue; }
			long amount = p.getNet().setScale(0, RoundingMode.HALF_UP).longValueExact();
			totalNet = totalNet.add(p.getNet());
			lines.add(new Line(lines.size() + 1, n.id(), n.code(), n.fullName(), PayrollExports.ascii(acc.accountHolderName()).toUpperCase(),
					acc.accountNumber(), acc.bankName(), acc.bankCode(), acc.branchName(), amount, "LUONG THANG " + period + " " + n.code()));
		}
		long total = lines.stream().mapToLong(Line::amount).sum();
		return new Built(lines, new Preview(runId, run.getYear(), run.getMonth(), lines.size(), total, totalNet,
				BigDecimal.valueOf(total).subtract(totalNet), excluded));
	}
}
