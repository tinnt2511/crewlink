package vn.crewlink.graph.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nút trong cây nguồn gốc. {@code kind}: PayslipLine, FormulaVersion, TimesheetSnapshot, DailyAttendance, PunchLog, Request, Roster.
 * {@code detail} chỉ gồm khóa/nhãn (mã, ngày, loại, hướng/nguồn log) — không có số tiền, giá trị đầu vào hay số phút công.
 */
record LineageNode(String kind, String id, Map<String, Object> detail, List<LineageNode> children) {}
record PayslipLineLineage(UUID lineId, UUID employeeId, String componentCode, int formulaVersion, UUID runId, Integer year, Integer month,
		int depth, LineageNode tree) {}
record AffectedRun(UUID runId, int year, int month, List<UUID> lineIds) {}
record AffectedRuns(UUID employeeId, LocalDate date, UUID adjustmentId, List<AffectedRun> runs) {}
