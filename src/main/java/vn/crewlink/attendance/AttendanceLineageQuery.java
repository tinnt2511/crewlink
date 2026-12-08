package vn.crewlink.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Nguồn gốc của bảng công đã chốt, phục vụ truy vết dòng lương. Chỉ trả khóa tham chiếu và nhãn không phải số tiền.
 * <p>
 * Liên kết ngày → log/đơn/phân ca được <b>ghi lại lúc tính công</b> ({@link #RECORDED}) và đóng băng cùng bảng công tháng khi chốt. Tháng chốt trước khi có
 * bảng ghi nhận được backfill bằng cách dựng lại từ dữ liệu hiện có ({@link #DERIVED}, "suy ra") — không phải bằng chứng tại thời điểm tính nên luôn phân biệt
 * được với bản ghi lại. {@link #rebuild} dựng lại độc lập bằng đúng hàm cửa sổ ngày của engine để đối chiếu drift với bản đã ghi. Dữ liệu tháng chưa chốt không được trả.
 */
public interface AttendanceLineageQuery {
	/** Nguồn của một ngày công: {@code kind} là PUNCH, REQUEST hoặc ROSTER; {@code detail} và {@code at} mô tả thêm (hướng/nguồn log, loại đơn, giờ log). */
	record Source(String kind, UUID id, String detail, Instant at) {}
	/** Điều chỉnh log của HR trong ngày: nhập tay (MANUAL) hoặc hủy (VOID). {@code punchId} là log bị tác động. */
	record Adjustment(UUID id, String kind, UUID punchId) {}
	/** {@code origin}: {@link #RECORDED} hoặc {@link #DERIVED}. */
	record Day(UUID dailyId, LocalDate workDate, String origin, List<Source> sources, List<Adjustment> adjustments) {}
	/** {@code snapshotId} là bản ghi bảng công tháng đã đóng băng của nhân viên. */
	record Month(UUID snapshotId, UUID employeeId, List<Day> days) {}

	String PUNCH = "PUNCH";
	String REQUEST = "REQUEST";
	String ROSTER = "ROSTER";
	String MANUAL = "MANUAL";
	String VOID = "VOID";
	String RECORDED = "RECORDED";
	String DERIVED = "DERIVED";

	/** Ngày công mà một điều chỉnh (nhập tay hoặc hủy log) tác động. */
	record AdjustmentRef(UUID employeeId, LocalDate workDate) {}

	/** Điều chỉnh theo mã của nó, qua ngày công mà nó đã tác động; rỗng nếu không có hoặc thuộc công ty khác. */
	java.util.Optional<AdjustmentRef> adjustment(UUID tenantId, UUID adjustmentId);

	/** Bảng công tháng đã chốt của các nhân viên; nhân viên không có dòng chốt bị bỏ qua; tháng chưa chốt trả rỗng. */
	List<Month> month(UUID tenantId, int year, int month, Collection<UUID> employeeIds);

	/** Dựng lại từ dữ liệu hiện có, không đọc liên kết đã lưu và không ghi gì: công cụ đối chiếu drift giữa bản ghi lại và quy tắc/dữ liệu hiện hành. */
	List<Month> rebuild(UUID tenantId, int year, int month, Collection<UUID> employeeIds);
}
