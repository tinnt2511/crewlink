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
		List<Line> lines = rows.stream().map(r -> new Line(r.lineId(), r.employeeId(), r.code(), r.version(), attendanceCodes.get(r.employeeId()).contains(r.code()))).toList();
		return new RunLines(runId, (Integer) run[0], (Integer) run[1], (String) run[2], lines);
	}

	private static Set<String> keys(String inputsJson) {
		try {
			Set<String> keys = new HashSet<>();
			JSON.readTree(inputsJson).fieldNames().forEachRemaining(keys::add);
			return keys;
		}
		catch (JsonProcessingException ex) { throw new IllegalStateException("Đầu vào dòng lương không phải JSON", ex); }
	}
}
