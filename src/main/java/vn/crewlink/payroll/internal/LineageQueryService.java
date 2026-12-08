package vn.crewlink.payroll.internal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.payroll.PayrollLineageQuery;

@Service
@Transactional(readOnly = true)
class LineageQueryService implements PayrollLineageQuery {
	private static final ObjectMapper JSON = new ObjectMapper();
	private final JdbcTemplate jdbc;
	LineageQueryService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	@Override
	public RunLines lines(UUID tenantId, UUID runId) {
		var run = jdbc.query("SELECT year, month, status FROM payroll_runs WHERE id = ? AND tenant_id = ?", (rs, n) -> new Object[] {rs.getInt(1), rs.getInt(2), rs.getString(3)},
				runId, tenantId).stream().findFirst().orElseThrow(() -> new NoSuchElementException("Không tìm thấy kỳ lương: " + runId));
		record Row(UUID lineId, UUID employeeId, String code, int version, Set<String> inputs) {}
		List<Row> rows = new ArrayList<>();
		jdbc.query("SELECT l.id, p.employee_id, l.component_code, l.formula_version, l.inputs::text FROM payroll_payslip_lines l "
				+ "JOIN payroll_payslips p ON p.id = l.payslip_id WHERE p.run_id = ? AND p.status = 'OK' ORDER BY p.employee_id, l.sort_order",
				rs -> { rows.add(new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), keys(rs.getString(5)))); }, runId);
		// Dòng dùng biến bảng công trực tiếp, hoặc dùng kết quả của một dòng khác (cùng phiếu) mà dòng đó phụ thuộc bảng công (bao đóng bắc cầu).
		Map<UUID, Set<String>> attendanceCodes = new HashMap<>();
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Row r : rows) {
				Set<String> codes = attendanceCodes.computeIfAbsent(r.employeeId(), k -> new HashSet<>());
				boolean depends = r.inputs().stream().anyMatch(k -> PayrollVariables.ATTENDANCE.contains(k) || codes.contains(k));
				if (depends && codes.add(r.code())) changed = true;
			}
		}
		Map<UUID, List<Input>> inputs = inputs(tenantId, runId, rows.stream().map(r -> new Derive(r.lineId(), r.employeeId(), r.code(), r.inputs())).toList(), (Integer) run[0], (Integer) run[1]);
		List<Line> lines = rows.stream().map(r -> new Line(r.lineId(), r.employeeId(), r.code(), r.version(), attendanceCodes.get(r.employeeId()).contains(r.code()),
				inputs.getOrDefault(r.lineId(), List.of()))).toList();
		return new RunLines(runId, (Integer) run[0], (Integer) run[1], (String) run[2], lines);
	}

	@Override
	public java.util.Optional<LineRef> line(UUID tenantId, UUID lineId) {
		return jdbc.query("""
				SELECT l.id, p.employee_id, l.component_code, l.formula_version, r.id, r.year, r.month
				  FROM payroll_payslip_lines l JOIN payroll_payslips p ON p.id = l.payslip_id JOIN payroll_runs r ON r.id = p.run_id
				 WHERE l.id = ? AND r.tenant_id = ? AND r.status = 'LOCKED' AND p.status = 'OK'
				""", (rs, n) -> new LineRef(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4),
				rs.getObject(5, UUID.class), rs.getInt(6), rs.getInt(7)), lineId, tenantId).stream().findFirst();
	}

	@Override
	public List<UUID> lockedRuns(UUID tenantId, int year, int month) {
		return jdbc.queryForList("SELECT id FROM payroll_runs WHERE tenant_id = ? AND year = ? AND month = ? AND status = 'LOCKED'", UUID.class, tenantId, year, month);
	}

	private record Derive(UUID lineId, UUID employeeId, String code, Set<String> variables) {}

	/**
	 * Hồ sơ lương/tham số pháp lý của từng dòng: đọc bản ghi lúc tính. Kỳ không có dòng nào được ghi (khóa trước V71) thì dựng lại theo bản ghi hiệu lực
	 * cuối kỳ và đánh dấu DERIVED, kế thừa đầu vào qua các thành phần dùng kết quả của nhau như {@code PayrollRunService}.
	 */
	private Map<UUID, List<Input>> inputs(UUID tenantId, UUID runId, List<Derive> rows, int year, int month) {
		Map<UUID, List<Input>> result = new HashMap<>();
		jdbc.query("""
				SELECT i.line_id, i.ref_type, i.ref_id, i.variable, lp.code, coalesce(lp.effective_from, sr.effective_from)
				FROM payroll_payslip_line_inputs i JOIN payroll_payslip_lines l ON l.id = i.line_id JOIN payroll_payslips p ON p.id = l.payslip_id
				LEFT JOIN legal_parameter_versions lp ON i.ref_type = 'LEGAL_PARAMETER' AND lp.id = i.ref_id
				LEFT JOIN salary_records sr ON i.ref_type = 'SALARY_RECORD' AND sr.id = i.ref_id
				WHERE p.run_id = ? AND p.status = 'OK'
				""", rs -> { result.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>()).add(new Input(rs.getString(2), rs.getObject(3, UUID.class),
				rs.getString(4), rs.getString(5), rs.getObject(6, java.time.LocalDate.class), RECORDED)); }, runId);
		if (!result.isEmpty() || rows.isEmpty()) return result;
		java.time.LocalDate periodEnd = java.time.YearMonth.of(year, month).atEndOfMonth();
		Map<UUID, Input> salary = new HashMap<>();
		jdbc.query("SELECT employee_id, id, effective_from FROM salary_records WHERE tenant_id = ? AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?)",
				rs -> { salary.put(rs.getObject(1, UUID.class), new Input(SALARY_RECORD, rs.getObject(2, UUID.class), null, null, rs.getObject(3, java.time.LocalDate.class), DERIVED)); },
				tenantId, periodEnd, periodEnd);
		Map<String, List<Input>> legal = new HashMap<>();
		jdbc.query("SELECT code, id, effective_from FROM legal_parameter_versions WHERE tenant_id = ? AND effective_from <= ? AND (effective_to IS NULL OR effective_to > ?) ORDER BY code, region_code, bracket_from",
				rs -> { legal.computeIfAbsent(rs.getString(1), k -> new ArrayList<>()).add(new Input(LEGAL_PARAMETER, rs.getObject(2, UUID.class), null, rs.getString(1), rs.getObject(3, java.time.LocalDate.class), DERIVED)); },
				tenantId, periodEnd, periodEnd);
		Map<UUID, String> formulas = new HashMap<>();
		jdbc.query("SELECT l.id, l.formula FROM payroll_payslip_lines l JOIN payroll_payslips p ON p.id = l.payslip_id WHERE p.run_id = ?", rs -> { formulas.put(rs.getObject(1, UUID.class), rs.getString(2)); }, runId);
		Map<UUID, Map<String, Set<Input>>> byEmployee = new HashMap<>();
		for (Derive r : rows) { // rows theo thứ tự tính trong phiếu nên thành phần phụ thuộc đứng sau thành phần nó dùng
			Map<String, Set<Input>> byCode = byEmployee.computeIfAbsent(r.employeeId(), k -> new HashMap<>());
			Set<Input> own = new java.util.LinkedHashSet<>();
			for (String variable : r.variables()) {
				switch (variable) {
					case "luong_cb", "phu_cap" -> { Input s = salary.get(r.employeeId()); if (s != null) own.add(with(s, variable)); }
					case "tl_bhxh_nv" -> legal.getOrDefault("SOCIAL_INSURANCE_EMPLOYEE_RATE", List.of()).stream().findFirst().ifPresent(i -> own.add(with(i, variable)));
					case "tl_bhxh_dn" -> legal.getOrDefault("SOCIAL_INSURANCE_EMPLOYER_RATE", List.of()).stream().findFirst().ifPresent(i -> own.add(with(i, variable)));
					default -> own.addAll(byCode.getOrDefault(variable, Set.of()));
				}
			}
			if (formulas.getOrDefault(r.lineId(), "").contains("THUE_LUY_TIEN"))
				legal.getOrDefault("PERSONAL_INCOME_TAX_BRACKET", List.of()).forEach(i -> own.add(with(i, "THUE_LUY_TIEN")));
			byCode.put(r.code(), own);
			if (!own.isEmpty()) result.put(r.lineId(), new ArrayList<>(own));
		}
		return result;
	}

	private static Input with(Input input, String variable) { return new Input(input.type(), input.id(), variable, input.code(), input.effectiveFrom(), input.origin()); }

	private static Set<String> keys(String inputsJson) {
		try {
			Set<String> keys = new HashSet<>();
			JSON.readTree(inputsJson).fieldNames().forEachRemaining(keys::add);
			return keys;
		}
		catch (JsonProcessingException ex) { throw new IllegalStateException("Đầu vào dòng lương không phải JSON", ex); }
	}
}
