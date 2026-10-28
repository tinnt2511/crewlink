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
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.attendance.AttendanceMonthQuery;
import vn.crewlink.audit.AuditActions;
import vn.crewlink.audit.AuditEntityTypes;
import vn.crewlink.audit.AuditTrail;
import vn.crewlink.catalog.LegalParameterQuery;
import vn.crewlink.catalog.LegalParameterView;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.payroll.PayrollPermissions;
import vn.crewlink.payroll.PayrollPolicyVariables;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.policy.PolicyQuery;
import vn.crewlink.policy.PolicyResolution;
import vn.crewlink.salary.SalaryQuery;
import vn.crewlink.salary.SalaryRecordView;

/**
 * Chạy lương theo kỳ (batch có snapshot, nguyên tắc kiến trúc 3). Đầu vào duy nhất cho công là bảng công
 * đã chốt; lương không đọc công ngày trực tiếp (ADR-03). Kỳ DRAFT tính lại được vô hạn lần và idempotent
 * theo (run, employee); sau khi khóa thì bất biến.
 */
@Service
class PayrollRunService {
	private static final int CHUNK = 200;
	private static final BigDecimal DEFAULT_STANDARD_DAYS = BigDecimal.valueOf(26);
	private static final BigDecimal DEFAULT_VARIANCE = BigDecimal.valueOf(20);
	private final PayComponentRepository components;
	private final PayComponentVersionRepository versions;
	private final PayrollRunRepository runs;
	private final PayslipRepository payslips;
	private final PayslipLineRepository lines;
	private final AttendanceMonthQuery attendance;
	private final SalaryQuery salaries;
	private final LegalParameterQuery legal;
	private final EmployeeQuery employees;
	private final PayrollAccess access;
	private final AuditTrail audit;
	private final JdbcTemplate jdbc;
	private final org.springframework.context.ApplicationEventPublisher events;
	private final ComponentOrderService order;
	private final PolicyQuery policies;
	PayrollRunService(PayComponentRepository components, PayComponentVersionRepository versions,
			PayrollRunRepository runs, PayslipRepository payslips, PayslipLineRepository lines,
			AttendanceMonthQuery attendance, SalaryQuery salaries, LegalParameterQuery legal,
			EmployeeQuery employees, PayrollAccess access, AuditTrail audit, JdbcTemplate jdbc,
			org.springframework.context.ApplicationEventPublisher events, ComponentOrderService order,
			PolicyQuery policies) {
		this.components = components; this.versions = versions; this.runs = runs; this.payslips = payslips;
		this.lines = lines; this.attendance = attendance; this.salaries = salaries; this.legal = legal;
		this.employees = employees; this.access = access; this.audit = audit; this.jdbc = jdbc; this.events = events; this.order = order; this.policies = policies;
	}

	/** Thành phần đã chọn version hiệu lực cuối kỳ, kèm công thức đã parse để dùng lại cho mọi nhân viên. */
	private record Step(PayComponent component, PayComponentVersion version, Formula formula) {}

	/** Chính sách đã tải trước cho cả kỳ: biến chính sách mà công thức thực sự dùng và chính sách thắng của từng nhân viên theo loại. */
	private record PolicyContext(List<PayrollPolicyVariables.Binding> bindings, Map<String, Map<UUID, PolicyResolution>> byType) {}

	@Transactional
	RunView calculate(UUID tenantId, CalculateRequest request) {
		access.requireCompany(PayrollPermissions.PAYROLL_RUN, tenantId);
		int year = request.year(), month = request.month();
		BigDecimal standardDays = request.standardDays() == null ? DEFAULT_STANDARD_DAYS : request.standardDays();
		BigDecimal threshold = request.varianceThreshold() == null ? DEFAULT_VARIANCE : request.varianceThreshold();
		lock(tenantId, year, month);
		if (!attendance.isClosed(tenantId, year, month))
			throw new BusinessConflictException("Bảng công tháng " + month + "/" + year + " chưa chốt");
		PayrollRun run = runs.findByTenantIdAndYearAndMonth(tenantId, year, month).orElse(null);
		if (run != null && run.getStatus().equals("LOCKED")) throw new BusinessConflictException("Kỳ lương đã khóa");
		LocalDate periodEnd = YearMonth.of(year, month).atEndOfMonth();
		List<Step> steps = steps(tenantId, periodEnd);

		List<String> warnings = new ArrayList<>();
		Map<UUID, AttendanceMonthQuery.Line> attendanceByEmployee = new HashMap<>();
		for (AttendanceMonthQuery.Line line : attendance.lines(tenantId, year, month)) attendanceByEmployee.put(line.employeeId(), line);
		Map<UUID, SalaryRecordView> salaryByEmployee = new HashMap<>();
		for (SalaryRecordView s : salaries.effectiveAt(tenantId, periodEnd)) salaryByEmployee.put(s.employeeId(), s);
		List<EmployeeQuery.Summary> active = employees.employedBetween(tenantId, YearMonth.of(year, month).atDay(1), periodEnd).stream()
				.sorted(Comparator.comparing(EmployeeQuery.Summary::code)).toList();
		LegalRates rates = new LegalRates(legal.at(tenantId, periodEnd));
		Map<UUID, BigDecimal> previousNet = previousNet(tenantId, year, month);
		PolicyContext policyContext = policyContext(tenantId, steps, active, periodEnd);

		if (run == null) run = runs.save(new PayrollRun(tenantId, year, month, standardDays, threshold, access.userId()));
		else {
			// Bulk delete đi thẳng DB nên phải xóa dòng trước phiếu để thỏa khóa ngoại, rồi mới tính lại.
			lines.deleteByRunId(run.getId());
			payslips.deleteByRunId(run.getId());
			run.recalculate(standardDays, threshold, access.userId());
		}
		int skippedNoSalary = 0;
		List<EmployeeQuery.Summary> batch = new ArrayList<>();
		for (EmployeeQuery.Summary employee : active) {
			if (!salaryByEmployee.containsKey(employee.id())) { skippedNoSalary++; continue; }
			batch.add(employee);
			if (batch.size() == CHUNK) { persist(run, steps, batch, salaryByEmployee, attendanceByEmployee, rates, standardDays, previousNet, policyContext); batch.clear(); }
		}
		if (!batch.isEmpty()) persist(run, steps, batch, salaryByEmployee, attendanceByEmployee, rates, standardDays, previousNet, policyContext);
		if (skippedNoSalary > 0) warnings.add(skippedNoSalary + " nhân viên đang hoạt động chưa có hồ sơ lương hiệu lực cuối kỳ nên không được tính");
		if (previousNet.isEmpty()) warnings.add("Không có kỳ lương tháng trước để so sánh chênh lệch");
		audit.record(tenantId, AuditEntityTypes.PAYROLL_RUN, run.getId(), AuditActions.CALCULATED, Set.of("year", "month", "standardDays", "varianceThreshold"));
		return summarize(run, warnings);
	}

	private void persist(PayrollRun run, List<Step> steps, List<EmployeeQuery.Summary> employeesInChunk,
			Map<UUID, SalaryRecordView> salaryByEmployee, Map<UUID, AttendanceMonthQuery.Line> attendanceByEmployee,
			LegalRates rates, BigDecimal standardDays, Map<UUID, BigDecimal> previousNet, PolicyContext policyContext) {
		List<Payslip> slips = new ArrayList<>();
		Map<UUID, List<PayslipLine>> pendingLines = new LinkedHashMap<>();
		Map<UUID, List<Set<InputRef>>> pendingRefs = new HashMap<>(); // song song với pendingLines
		for (EmployeeQuery.Summary employee : employeesInChunk) {
			SalaryRecordView salary = salaryByEmployee.get(employee.id());
			AttendanceMonthQuery.Line line = attendanceByEmployee.get(employee.id());
			Map<String, BigDecimal> values = new HashMap<>();
			values.put("luong_cb", salary.baseSalary());
			values.put("phu_cap", salary.allowance());
			values.put("cong_chuan", standardDays);
			values.put("cong_thuc_te", BigDecimal.valueOf(line == null ? 0 : line.daysPresent() + line.explanationDays()));
			values.put("gio_lam", line == null ? BigDecimal.ZERO
					: hours(line.workedMinutes()));
			values.put("ngay_giai_trinh", BigDecimal.valueOf(line == null ? 0 : line.explanationDays()));
			values.put("ngay_nghi_huong_luong", line == null ? BigDecimal.ZERO : line.paidLeaveDays());
			values.put("ngay_vang", BigDecimal.valueOf(line == null ? 0 : line.absentDays()));
			values.put("gio_ot_thuong", hours(line == null ? 0 : line.otWeekdayMinutes()));
			values.put("gio_ot_nghi", hours(line == null ? 0 : line.otRestMinutes()));
			values.put("gio_ot_le", hours(line == null ? 0 : line.otHolidayMinutes()));
			values.put("gio_dem", hours(line == null ? 0 : line.nightMinutes()));
			values.put("phut_di_muon", BigDecimal.valueOf(line == null ? 0 : line.lateMinutes()));
			values.put("phut_ve_som", BigDecimal.valueOf(line == null ? 0 : line.earlyMinutes()));
			rates.employeeRate().ifPresent(r -> values.put("tl_bhxh_nv", r));
			rates.employerRate().ifPresent(r -> values.put("tl_bhxh_dn", r));
			Map<String, Map<String, Object>> sources = policyValues(policyContext, employee.id(), values);
			Payslip slip;
			List<PayslipLine> slipLines = new ArrayList<>();
			List<Set<InputRef>> slipRefs = new ArrayList<>();
			Map<String, Set<InputRef>> refsByCode = new HashMap<>(); // thành phần dùng kết quả thành phần khác thì kế thừa đầu vào của nó
			try {
				BigDecimal gross = BigDecimal.ZERO, deductions = BigDecimal.ZERO;
				int order = 0;
				List<Object[]> computed = new ArrayList<>();
				for (Step step : steps) {
					boolean[] taxUsed = {false};
					Formula.Context context = new Formula.Context() {
						public BigDecimal variable(String name) {
							BigDecimal value = values.get(name);
							if (value == null) throw new Formula.FormulaException(missingMessage(name));
							return value;
						}
						public BigDecimal progressiveTax(BigDecimal taxable) { taxUsed[0] = true; return rates.progressiveTax(taxable); }
					};
					BigDecimal value;
					try { // Làm tròn đến đồng ở từng thành phần: VND không có phần thập phân và các thành phần sau dùng đúng số đã làm tròn.
					value = step.formula().evaluate(context).setScale(0, RoundingMode.HALF_UP); }
					catch (ArithmeticException | Formula.FormulaException ex) {
						throw new Formula.FormulaException(step.component().getCode() + ": " + ex.getMessage());
					}
					values.put(step.component().getCode(), value);
					Map<String, String> inputs = new LinkedHashMap<>();
					for (String variable : step.formula().variables()) inputs.put(variable, values.get(variable).toPlainString());
					Set<InputRef> refs = new java.util.LinkedHashSet<>();
					for (String variable : step.formula().variables()) {
						if (variable.equals("luong_cb") || variable.equals("phu_cap")) refs.add(new InputRef(InputRef.SALARY_RECORD, salary.id(), variable));
						else if (variable.equals("tl_bhxh_nv")) rates.employeeRateId().ifPresent(id -> refs.add(new InputRef(InputRef.LEGAL_PARAMETER, id, variable)));
						else if (variable.equals("tl_bhxh_dn")) rates.employerRateId().ifPresent(id -> refs.add(new InputRef(InputRef.LEGAL_PARAMETER, id, variable)));
						else refs.addAll(refsByCode.getOrDefault(variable, Set.of()));
					}
					if (taxUsed[0]) rates.taxBracketIds().forEach(id -> refs.add(new InputRef(InputRef.LEGAL_PARAMETER, id, "THUE_LUY_TIEN")));
					refsByCode.put(step.component().getCode(), refs);
					computed.add(new Object[] { step, value, inputs, order++, refs });
					if (step.component().getKind().equals("EARNING")) gross = gross.add(value);
					else if (step.component().getKind().equals("DEDUCTION")) deductions = deductions.add(value);
				}
				String note = line == null ? "Không có dữ liệu chấm công trong bảng công đã chốt" : null;
				slip = Payslip.ok(run.getId(), run.getTenantId(), employee.id(), gross, deductions, note, sources);
				BigDecimal previous = previousNet.get(employee.id());
				if (previous != null) slip.compareWith(previous, variance(slip.getNet(), previous));
				for (Object[] c : computed) {
					Step step = (Step) c[0];
					@SuppressWarnings("unchecked") Map<String, String> inputs = (Map<String, String>) c[2];
					slipLines.add(new PayslipLine(null, step.component().getCode(), step.component().getName(),
							step.component().getKind(), (BigDecimal) c[1], step.version().getFormula(),
							step.version().getVersion(), inputs, (Integer) c[3]));
					@SuppressWarnings("unchecked") Set<InputRef> refs = (Set<InputRef>) c[4];
					slipRefs.add(refs);
				}
			} catch (Formula.FormulaException ex) {
				slip = Payslip.error(run.getId(), run.getTenantId(), employee.id(), ex.getMessage());
				slipLines.clear(); slipRefs.clear();
			}
			slips.add(slip);
			pendingLines.put(employee.id(), slipLines); pendingRefs.put(employee.id(), slipRefs);
		}
		payslips.saveAll(slips);
		List<PayslipLine> toSave = new ArrayList<>();
		List<Set<InputRef>> toSaveRefs = new ArrayList<>();
		for (Payslip slip : slips) {
			List<PayslipLine> own = pendingLines.get(slip.getEmployeeId());
			for (int i = 0; i < own.size(); i++) {
				PayslipLine l = own.get(i);
				toSave.add(new PayslipLine(slip.getId(), l.getComponentCode(), l.getComponentName(), l.getKind(),
						l.getValue(), l.getFormula(), l.getFormulaVersion(), l.getInputs(), l.getSortOrder()));
				toSaveRefs.add(pendingRefs.get(slip.getEmployeeId()).get(i));
			}
		}
		lines.saveAll(toSave);
		payslips.flush(); lines.flush();
		recordInputs(toSave, toSaveRefs);
	}

	/** Hồ sơ lương/tham số pháp lý đã dùng cho từng dòng: ghi khóa tham chiếu sau khi dòng đã flush (khóa ngoại cần dòng phiếu có trước). */
	private void recordInputs(List<PayslipLine> saved, List<Set<InputRef>> refs) {
		List<Object[]> rows = new ArrayList<>();
		for (int i = 0; i < saved.size(); i++)
			for (InputRef r : refs.get(i)) rows.add(new Object[] {saved.get(i).getId(), r.type(), r.id(), r.variable()});
		if (!rows.isEmpty()) jdbc.batchUpdate("INSERT INTO payroll_payslip_line_inputs (line_id, ref_type, ref_id, variable) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING", rows);
	}

	private record InputRef(String type, UUID id, String variable) {
		static final String SALARY_RECORD = "SALARY_RECORD", LEGAL_PARAMETER = "LEGAL_PARAMETER";
	}

	/**
	 * Tải trước chính sách của cả kỳ bằng một lần phân giải theo lô cho mỗi loại (nguồn Postgres, không phụ thuộc Neo4j), tại cuối kỳ như
	 * lương cơ bản và tham số pháp lý. Chỉ tải loại mà công thức hiệu lực thực sự tham chiếu.
	 */
	private PolicyContext policyContext(UUID tenantId, List<Step> steps, List<EmployeeQuery.Summary> active, LocalDate periodEnd) {
		Set<String> used = new java.util.HashSet<>();
		for (Step step : steps) used.addAll(step.formula().variables());
		List<PayrollPolicyVariables.Binding> bindings = PayrollVariables.POLICY.stream().filter(b -> used.contains(b.name())).toList();
		List<UUID> ids = active.stream().map(EmployeeQuery.Summary::id).toList();
		Map<String, Map<UUID, PolicyResolution>> byType = new HashMap<>();
		for (String type : bindings.stream().map(PayrollPolicyVariables.Binding::policyType).distinct().toList())
			byType.put(type, policies.resolveAll(tenantId, ids, type, periodEnd));
		return new PolicyContext(bindings, byType);
	}

	/** Đưa giá trị chính sách vào biến của nhân viên và trả nguồn gốc (chính sách thắng + cấp gán) của từng loại đã dùng để ghi vào phiếu. */
	private static Map<String, Map<String, Object>> policyValues(PolicyContext context, UUID employeeId, Map<String, BigDecimal> values) {
		Map<String, Map<String, Object>> sources = new LinkedHashMap<>();
		for (PayrollPolicyVariables.Binding binding : context.bindings()) {
			PolicyResolution resolution = context.byType().get(binding.policyType()).get(employeeId);
			if (resolution == null) continue;
			if (!sources.containsKey(binding.policyType())) {
				var winner = resolution.winner();
				Map<String, Object> source = new LinkedHashMap<>();
				source.put("policyId", resolution.policyId().toString()); source.put("policyName", resolution.name());
				source.put("level", winner.level()); source.put("targetId", winner.targetId().toString());
				source.put("depth", winner.depth()); source.put("assignmentId", winner.assignmentId().toString());
				sources.put(binding.policyType(), source);
			}
			Object raw = resolution.value().get(binding.key());
			if (raw instanceof Number n) values.put(binding.name(), new BigDecimal(n.toString()));
		}
		return sources.isEmpty() ? null : sources;
	}

	private static String missingMessage(String name) {
		var binding = PayrollVariables.policyBinding(name);
		if (binding.isPresent()) return "Chưa có chính sách " + binding.get().policyType() + " hiệu lực (hoặc thiếu khóa " + binding.get().key() + ") cho biến " + name;
		return PayrollVariables.isSystem(name) ? "Chưa có tham số pháp lý cho biến " + name : "Biến chưa có giá trị: " + name;
	}

	private static BigDecimal hours(int minutes) {
		return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
	}

	private static BigDecimal variance(BigDecimal current, BigDecimal previous) {
		if (previous.signum() == 0) return current.signum() == 0 ? BigDecimal.ZERO : null;
		return current.subtract(previous).multiply(BigDecimal.valueOf(100)).divide(previous.abs(), 2, RoundingMode.HALF_UP);
	}

	private Map<UUID, BigDecimal> previousNet(UUID tenantId, int year, int month) {
		YearMonth previous = YearMonth.of(year, month).minusMonths(1);
		Map<UUID, BigDecimal> result = new HashMap<>();
		runs.findByTenantIdAndYearAndMonth(tenantId, previous.getYear(), previous.getMonthValue()).ifPresent(run -> {
			for (Payslip p : payslips.findByRunId(run.getId())) if (p.getStatus().equals("OK")) result.put(p.getEmployeeId(), p.getNet());
		});
		return result;
	}

	private List<Step> steps(UUID tenantId, LocalDate periodEnd) {
		return order.resolve(tenantId, periodEnd).stream().map(r -> new Step(r.component(), r.version(), r.formula())).toList();
	}

	@Transactional
	RunView lock(UUID tenantId, UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_LOCK, tenantId);
		PayrollRun run = find(tenantId, runId);
		lock(tenantId, run.getYear(), run.getMonth());
		if (run.getStatus().equals("LOCKED")) throw new BusinessConflictException("Kỳ lương đã khóa");
		if (payslips.existsByRunIdAndStatus(run.getId(), "ERROR"))
			throw new BusinessConflictException("Còn phiếu lương lỗi; xử lý rồi tính lại trước khi khóa");
		run.lock(access.userId());
		runs.save(run);
		audit.record(tenantId, AuditEntityTypes.PAYROLL_RUN, run.getId(), AuditActions.LOCKED, Set.of("year", "month", "lockedBy"));
		events.publishEvent(new vn.crewlink.payroll.PayrollRunLocked(tenantId, run.getId(), run.getYear(), run.getMonth(),
				payslips.findByRunId(run.getId()).stream().filter(p -> p.getStatus().equals("OK")).map(Payslip::getEmployeeId)
						.collect(java.util.stream.Collectors.toSet())));
		return summarize(run, List.of());
	}

	@Transactional(readOnly = true)
	List<RunView> list(UUID tenantId) {
		access.requireCompany(PayrollPermissions.PAYROLL_READ, tenantId);
		return runs.findByTenantIdOrderByYearDescMonthDesc(tenantId).stream().map(r -> summarize(r, List.of())).toList();
	}

	@Transactional(readOnly = true)
	RunView get(UUID tenantId, UUID runId) {
		access.requireCompany(PayrollPermissions.PAYROLL_READ, tenantId);
		return summarize(find(tenantId, runId), List.of());
	}

	@Transactional(readOnly = true)
	List<PayslipRow> payslips(UUID tenantId, UUID runId) {
		PayrollRun run = find(tenantId, runId);
		YearMonth period = YearMonth.of(run.getYear(), run.getMonth());
		var visible = access.visible(PayrollPermissions.PAYROLL_READ, tenantId, period.atDay(1), period.atEndOfMonth());
		return rows(run, payslips.findByRunId(run.getId()).stream().filter(p -> visible.contains(p.getEmployeeId())).toList());
	}

	@Transactional(readOnly = true)
	PayslipDetail detail(UUID tenantId, UUID runId, UUID employeeId) {
		PayrollRun run = find(tenantId, runId);
		YearMonth period = YearMonth.of(run.getYear(), run.getMonth());
		access.requireEmployee(PayrollPermissions.PAYROLL_READ, tenantId, employeeId, period.atDay(1), period.atEndOfMonth());
		return detail(run, employeeId);
	}

	/** ES-01: nhân viên chỉ xem phiếu của chính mình và chỉ của kỳ đã khóa, tức đã được duyệt. */
	@Transactional(readOnly = true)
	List<PayslipDetail> mine(UUID tenantId, int year) {
		return slipsOf(tenantId, access.ownEmployee(PayrollPermissions.PAYSLIP_VIEW), year);
	}

	/** Người có PAYROLL_READ xem phiếu của một nhân viên bất kỳ trong công ty; như phiếu của chính mình, chỉ lấy kỳ đã khóa. */
	@Transactional(readOnly = true)
	List<PayslipDetail> ofEmployee(UUID tenantId, UUID employeeId, int year) {
		access.requireEmployee(PayrollPermissions.PAYROLL_READ, tenantId, employeeId, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31));
		return slipsOf(tenantId, employeeId, year);
	}

	private List<PayslipDetail> slipsOf(UUID tenantId, UUID employeeId, int year) {
		List<PayslipDetail> result = new ArrayList<>();
		for (PayrollRun run : runs.findByTenantIdOrderByYearDescMonthDesc(tenantId)) {
			if (run.getYear() != year || !run.getStatus().equals("LOCKED")) continue;
			payslips.findByRunIdAndEmployeeId(run.getId(), employeeId).filter(p -> p.getStatus().equals("OK"))
					.ifPresent(p -> result.add(detail(run, employeeId)));
		}
		return result;
	}

	private PayslipDetail detail(PayrollRun run, UUID employeeId) {
		Payslip slip = payslips.findByRunIdAndEmployeeId(run.getId(), employeeId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy phiếu lương"));
		List<LineView> views = lines.findByPayslipIdOrderBySortOrder(slip.getId()).stream().map(l -> new LineView(
				l.getId(), l.getComponentCode(), l.getComponentName(), l.getKind(), l.getValue(), l.getFormula(),
				l.getFormulaVersion(), l.getInputs())).toList();
		return new PayslipDetail(run.getId(), run.getYear(), run.getMonth(), run.getStatus(),
				rows(run, List.of(slip)).get(0), views, sourceViews(slip));
	}

	private static List<PolicySourceView> sourceViews(Payslip slip) {
		if (slip.getPolicySources() == null) return List.of();
		return slip.getPolicySources().entrySet().stream().map(e -> new PolicySourceView(e.getKey(),
				UUID.fromString((String) e.getValue().get("policyId")), (String) e.getValue().get("policyName"), (String) e.getValue().get("level"),
				UUID.fromString((String) e.getValue().get("targetId")), ((Number) e.getValue().get("depth")).intValue(),
				UUID.fromString((String) e.getValue().get("assignmentId")))).toList();
	}

	private List<PayslipRow> rows(PayrollRun run, List<Payslip> slips) {
		Map<UUID, EmployeeQuery.Summary> names = new HashMap<>();
		for (EmployeeQuery.Summary s : employees.summaries(slips.stream().map(Payslip::getEmployeeId).toList())) names.put(s.id(), s);
		return slips.stream().map(p -> {
			EmployeeQuery.Summary e = names.get(p.getEmployeeId());
			// Thực lĩnh âm luôn gắn cờ, kể cả khi không có kỳ trước để so sánh.
			boolean flagged = p.getNet().signum() < 0 || (p.getVariancePercent() != null
					&& p.getVariancePercent().abs().compareTo(run.getVarianceThreshold()) > 0);
			return new PayslipRow(p.getEmployeeId(), e == null ? null : e.code(), e == null ? null : e.fullName(),
					p.getStatus(), p.getErrorMessage(), p.getNote(), p.getGross(), p.getDeductions(), p.getNet(),
					p.getPreviousNet(), p.getVariancePercent(), flagged);
		}).sorted(Comparator.comparing(PayslipRow::employeeCode, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
	}

	private RunView summarize(PayrollRun run, List<String> warnings) {
		List<PayslipRow> rows = rows(run, payslips.findByRunId(run.getId()));
		BigDecimal gross = BigDecimal.ZERO, deductions = BigDecimal.ZERO, net = BigDecimal.ZERO;
		int errors = 0, flagged = 0;
		for (PayslipRow row : rows) {
			if (row.status().equals("ERROR")) { errors++; continue; }
			gross = gross.add(row.gross()); deductions = deductions.add(row.deductions()); net = net.add(row.net());
			if (row.flagged()) flagged++;
		}
		return new RunView(run.getId(), run.getYear(), run.getMonth(), run.getStatus(), run.getStandardDays(),
				run.getVarianceThreshold(), rows.size(), errors, flagged, gross, deductions, net,
				run.getCalculatedBy(), run.getCalculatedAt(), run.getLockedBy(), run.getLockedAt(), warnings);
	}

	private PayrollRun find(UUID tenantId, UUID runId) {
		return runs.findByIdAndTenantId(runId, tenantId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy kỳ lương"));
	}

	private void lock(UUID tenantId, int year, int month) {
		long key = tenantId.getMostSignificantBits() ^ tenantId.getLeastSignificantBits() ^ 0x5041594CL ^ ((long) year << 16) ^ month;
		jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> null, key);
	}

	/** Tham số pháp lý hiệu lực cuối kỳ; thiếu cấu hình thì biến không được cấp và công thức dùng nó báo lỗi rõ ràng. */
	private static final class LegalRates {
		private final List<LegalParameterView> params;
		LegalRates(List<LegalParameterView> params) { this.params = params; }
		java.util.Optional<BigDecimal> employeeRate() { return rate("SOCIAL_INSURANCE_EMPLOYEE_RATE"); }
		java.util.Optional<BigDecimal> employerRate() { return rate("SOCIAL_INSURANCE_EMPLOYER_RATE"); }
		java.util.Optional<UUID> employeeRateId() { return paramId("SOCIAL_INSURANCE_EMPLOYEE_RATE"); }
		java.util.Optional<UUID> employerRateId() { return paramId("SOCIAL_INSURANCE_EMPLOYER_RATE"); }
		private java.util.Optional<UUID> paramId(String code) { return params.stream().filter(p -> p.code().equals(code)).findFirst().map(LegalParameterView::id); }
		List<UUID> taxBracketIds() { return params.stream().filter(p -> p.code().equals("PERSONAL_INCOME_TAX_BRACKET")).map(LegalParameterView::id).toList(); }
		private java.util.Optional<BigDecimal> rate(String code) {
			return params.stream().filter(p -> p.code().equals(code)).findFirst()
					.map(p -> p.value().divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
		}
		BigDecimal progressiveTax(BigDecimal taxable) {
			List<LegalParameterView> brackets = params.stream().filter(p -> p.code().equals("PERSONAL_INCOME_TAX_BRACKET"))
					.sorted(Comparator.comparing(LegalParameterView::bracketFrom)).toList();
			if (brackets.isEmpty()) throw new Formula.FormulaException("Chưa cấu hình biểu thuế lũy tiến PERSONAL_INCOME_TAX_BRACKET");
			BigDecimal tax = BigDecimal.ZERO;
			for (LegalParameterView b : brackets) {
				BigDecimal upper = b.bracketTo() == null ? taxable : taxable.min(b.bracketTo());
				BigDecimal slice = upper.subtract(b.bracketFrom());
				if (slice.signum() > 0) tax = tax.add(slice.multiply(b.value()).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
			}
			return tax;
		}
	}
}
