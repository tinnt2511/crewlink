package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import vn.crewlink.attendance.AttendanceLineageQuery;
import vn.crewlink.employee.EmployeeQuery;
import vn.crewlink.graph.GraphPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.payroll.FormulaChanged;
import vn.crewlink.payroll.PayrollGraphSnapshot;
import vn.crewlink.payroll.PayrollLineageQuery;

/**
 * Cây nguồn gốc của một dòng lương và truy vấn ngược "chỉnh sửa này ảnh hưởng kỳ lương nào", dựng theo yêu cầu từ dữ liệu của kỳ đã khóa ở Postgres
 * ({@link PayrollLineageQuery}, {@link AttendanceLineageQuery}; cả hai bất biến sau khi khóa/chốt công nên kết quả ổn định). Cấu trúc cố định:
 * dòng → công thức + hồ sơ lương/tham số pháp lý + bảng công (tầng 1) → ngày công (tầng 2) → log/đơn/phân ca (tầng 3).
 * Dòng lương không dùng biến bảng công chỉ có tầng công thức.
 */
@Service
class PayslipLineageService {
	static final int MAX_DEPTH = 3;
	private final PayrollLineageQuery payroll;
	private final PayrollGraphSnapshot formulas;
	private final AttendanceLineageQuery attendance;
	private final DataScopeService scopes;
	private final EmployeeQuery employees;
	PayslipLineageService(PayrollLineageQuery payroll, PayrollGraphSnapshot formulas, AttendanceLineageQuery attendance, DataScopeService scopes, EmployeeQuery employees) {
		this.payroll = payroll; this.formulas = formulas; this.attendance = attendance; this.scopes = scopes; this.employees = employees;
	}

	@SuppressWarnings("unchecked")
	PayslipLineLineage lineage(UUID tenantId, UUID lineId, int depth, boolean self) {
		if (depth < 1 || depth > MAX_DEPTH) throw new IllegalArgumentException("depth phải trong 1.." + MAX_DEPTH);
		var ref = payroll.line(tenantId, lineId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy dòng lương của kỳ đã khóa: " + lineId));
		authorize(tenantId, ref.employeeId(), self);
		var run = payroll.lines(tenantId, ref.runId());
		var line = run.lines().stream().filter(l -> l.lineId().equals(lineId)).findFirst()
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy dòng lương của kỳ đã khóa: " + lineId));

		List<LineageNode> level1 = new ArrayList<>();
		formulas.formulas(tenantId).stream().filter(f -> f.code().equals(ref.componentCode()) && f.version() == ref.formulaVersion()).findFirst()
				.ifPresent(f -> level1.add(formulaNode(f)));
		// Một hồ sơ lương/tham số có thể được nhiều biến lấy: gộp vào một nút với danh sách biến.
		for (var input : line.inputs()) {
			String kind = PayrollLineageQuery.SALARY_RECORD.equals(input.type()) ? "SalaryRecord" : "LegalParameter";
			var existing = level1.stream().filter(n -> n.kind().equals(kind) && n.id().equals(input.id().toString())).findFirst().orElse(null);
			if (existing == null) {
				Map<String, Object> detail = new LinkedHashMap<>();
				if (input.code() != null) detail.put("code", input.code());
				detail.put("effectiveFrom", input.effectiveFrom() == null ? null : input.effectiveFrom().toString());
				detail.put("variables", new ArrayList<String>());
				existing = new LineageNode(kind, input.id().toString(), detail, new ArrayList<>());
				level1.add(existing);
			}
			if (input.variable() != null) ((List<String>) existing.detail().get("variables")).add(input.variable());
		}
		if (line.usesAttendance()) {
			for (var month : attendance.month(tenantId, ref.year(), ref.month(), List.of(ref.employeeId()))) {
				Map<String, Object> detail = new LinkedHashMap<>();
				detail.put("employeeId", month.employeeId().toString()); detail.put("year", ref.year()); detail.put("month", ref.month());
				var snapshot = new LineageNode("TimesheetSnapshot", month.snapshotId().toString(), detail, new ArrayList<>());
				level1.add(snapshot);
				if (depth >= 2) for (var day : month.days()) snapshot.children().add(dayNode(day, month.employeeId(), depth >= 3));
				snapshot.children().sort(Comparator.comparing(c -> String.valueOf(c.detail().get("workDate"))));
			}
		}
		var tree = new LineageNode("PayslipLine", lineId.toString(), Map.of("componentCode", ref.componentCode(), "formulaVersion", ref.formulaVersion()), level1);
		return new PayslipLineLineage(lineId, ref.employeeId(), ref.componentCode(), ref.formulaVersion(), ref.runId(), ref.year(), ref.month(), depth, tree);
	}

	private static LineageNode formulaNode(FormulaChanged f) {
		Map<String, Object> detail = new LinkedHashMap<>();
		detail.put("version", f.version()); detail.put("formula", f.formula()); detail.put("refs", f.variables());
		detail.put("effectiveFrom", f.effectiveFrom().toString()); detail.put("effectiveTo", f.effectiveTo() == null ? null : f.effectiveTo().toString());
		detail.put("componentName", f.name());
		return new LineageNode("FormulaVersion", f.versionId().toString(), detail, new ArrayList<>());
	}

	private static LineageNode dayNode(AttendanceLineageQuery.Day day, UUID employeeId, boolean withSources) {
		Map<String, Object> detail = new LinkedHashMap<>();
		detail.put("employeeId", employeeId.toString()); detail.put("workDate", day.workDate().toString()); detail.put("origin", day.origin());
		var node = new LineageNode("DailyAttendance", day.dailyId().toString(), detail, new ArrayList<>());
		if (!withSources) return node;
		for (var s : day.sources()) {
			Map<String, Object> d = new LinkedHashMap<>();
			String kind;
			switch (s.kind()) {
				case AttendanceLineageQuery.PUNCH -> {
					kind = "PunchLog";
					String[] parts = s.detail().split("\\|");
					d.put("direction", parts[0]); d.put("source", parts[1]); d.put("occurredAt", s.at().toString());
				}
				case AttendanceLineageQuery.REQUEST -> { kind = "Request"; d.put("kind", s.detail()); }
				default -> { kind = "Roster"; d.put("workDate", day.workDate().toString()); }
			}
			node.children().add(new LineageNode(kind, s.id().toString(), d, new ArrayList<>()));
		}
		node.children().sort(Comparator.comparing((LineageNode c) -> c.kind()).thenComparing(c -> String.valueOf(c.detail().get("occurredAt"))));
		return node;
	}

	/** Chỉnh sửa công (theo mã điều chỉnh) hoặc ngày công của nhân viên ảnh hưởng tới kỳ lương nào; rỗng nếu tháng đó chưa được quyết toán ở kỳ lương khóa nào. */
	AffectedRuns affected(UUID tenantId, UUID employeeId, LocalDate date, UUID adjustmentId) {
		scopes.requireCompany(GraphPermissions.GRAPH_LINEAGE_QUERY, tenantId);
		if (adjustmentId != null) {
			var adjustment = attendance.adjustment(tenantId, adjustmentId).orElseThrow(() -> new NoSuchElementException("Không tìm thấy điều chỉnh: " + adjustmentId));
			employeeId = adjustment.employeeId();
			date = adjustment.workDate();
		}
		else {
			if (employeeId == null || date == null) throw new IllegalArgumentException("Cần adjustmentId hoặc cả employeeId và date");
			if (!employees.summary(employeeId).tenantId().equals(tenantId)) throw new AccessDeniedException("Nhân viên thuộc công ty khác");
		}
		final UUID employee = employeeId;
		final LocalDate day = date;
		List<AffectedRun> runs = new ArrayList<>();
		boolean traced = attendance.month(tenantId, day.getYear(), day.getMonthValue(), List.of(employee)).stream()
				.anyMatch(m -> m.days().stream().anyMatch(d -> d.workDate().equals(day)));
		if (traced)
			for (UUID runId : payroll.lockedRuns(tenantId, day.getYear(), day.getMonthValue())) {
				var run = payroll.lines(tenantId, runId);
				List<UUID> lineIds = run.lines().stream().filter(l -> l.employeeId().equals(employee) && l.usesAttendance()).map(PayrollLineageQuery.Line::lineId).toList();
				if (!lineIds.isEmpty()) runs.add(new AffectedRun(runId, run.year(), run.month(), lineIds));
			}
		runs.sort(Comparator.comparingInt(AffectedRun::year).thenComparingInt(AffectedRun::month));
		return new AffectedRuns(employee, day, adjustmentId, runs);
	}

	private void authorize(UUID tenantId, UUID employeeId, boolean self) {
		if (!self) { scopes.requireCompany(GraphPermissions.GRAPH_LINEAGE_QUERY, tenantId); return; }
		UUID me = scopes.grants(GraphPermissions.GRAPH_LINEAGE_SELF).stream().map(DataScopeService.Grant::employeeId).filter(id -> id != null).findFirst()
				.orElseThrow(() -> new AccessDeniedException("Tài khoản chưa liên kết nhân viên"));
		if (!me.equals(employeeId) || !employees.summary(me).tenantId().equals(tenantId)) throw new AccessDeniedException("Chỉ được xem nguồn gốc dòng lương của chính mình");
	}
}
