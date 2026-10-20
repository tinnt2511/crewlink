package vn.crewlink.payroll;

import java.util.List;
import java.util.UUID;

/**
 * Khóa tham chiếu của các dòng phiếu lương trong một kỳ, phục vụ truy vết (module graph chiếu sang Neo4j). Tuyệt đối không trả số tiền,
 * công thức hay giá trị đầu vào; {@code usesAttendance} cho biết dòng có dùng biến lấy từ bảng công (nên truy vết được về bảng công đã chốt).
 */
public interface PayrollLineageQuery {
	record Line(UUID lineId, UUID employeeId, String componentCode, int formulaVersion, boolean usesAttendance) {}
	record RunLines(UUID runId, int year, int month, String status, List<Line> lines) {}

	/** @throws java.util.NoSuchElementException nếu không có kỳ lương này trong công ty. */
	RunLines lines(UUID tenantId, UUID runId);
}
