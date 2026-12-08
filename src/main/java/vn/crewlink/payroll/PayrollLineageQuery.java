package vn.crewlink.payroll;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Khóa tham chiếu của các dòng phiếu lương trong một kỳ, phục vụ truy vết. Tuyệt đối không trả số tiền,
 * công thức hay giá trị đầu vào; {@code usesAttendance} cho biết dòng có dùng biến lấy từ bảng công (nên truy vết được về bảng công đã chốt).
 * <p>
 * {@code inputs} là hồ sơ lương và tham số pháp lý dòng đã dùng: chỉ khóa tham chiếu, biến/hàm công thức đã lấy nó, mã tham số và ngày hiệu lực —
 * không số tiền, không tỷ lệ. Kỳ khóa trước khi engine ghi nhận được dựng lại theo bản ghi hiệu lực cuối kỳ ({@link #DERIVED}).
 */
public interface PayrollLineageQuery {
	String SALARY_RECORD = "SALARY_RECORD";
	String LEGAL_PARAMETER = "LEGAL_PARAMETER";
	String RECORDED = "RECORDED";
	String DERIVED = "DERIVED";
	/** {@code code} chỉ có ở tham số pháp lý; {@code variable} là biến/hàm công thức (vd. luong_cb, tl_bhxh_nv, THUE_LUY_TIEN). */
	record Input(String type, UUID id, String variable, String code, LocalDate effectiveFrom, String origin) {}
	record Line(UUID lineId, UUID employeeId, String componentCode, int formulaVersion, boolean usesAttendance, List<Input> inputs) {}
	record RunLines(UUID runId, int year, int month, String status, List<Line> lines) {}

	/** Một dòng phiếu lương của kỳ đã khóa: nhân viên, thành phần, phiên bản công thức và kỳ chứa nó. */
	record LineRef(UUID lineId, UUID employeeId, String componentCode, int formulaVersion, UUID runId, int year, int month) {}

	/** @throws java.util.NoSuchElementException nếu không có kỳ lương này trong công ty. */
	RunLines lines(UUID tenantId, UUID runId);

	/** Dòng phiếu lương hợp lệ thuộc kỳ ĐÃ KHÓA của công ty; rỗng nếu không có, thuộc công ty khác hoặc kỳ chưa khóa. */
	java.util.Optional<LineRef> line(UUID tenantId, UUID lineId);

	/** Mã các kỳ đã khóa của công ty trong tháng (tối đa một kỳ mỗi tháng). */
	List<UUID> lockedRuns(UUID tenantId, int year, int month);
}
