package vn.crewlink.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Nguồn gốc của bảng công đã chốt, phục vụ truy vết dòng lương (module graph chiếu sang Neo4j). Chỉ trả khóa tham chiếu và nhãn không phải số tiền.
 * <p>
 * Liên kết ngày → log/đơn <b>không được ghi lại</b> lúc tính công; ở đây được dựng lại từ dữ liệu của tháng đã chốt (bất biến) bằng đúng hàm cửa sổ
 * ngày của engine công ({@code DailyCalculator.window}) nên không lệch với cách tính. Dữ liệu tháng chưa chốt không được trả.
 */
public interface AttendanceLineageQuery {
	/** Nguồn của một ngày công: {@code kind} là PUNCH, REQUEST hoặc ROSTER; {@code detail} và {@code at} mô tả thêm (hướng/nguồn log, loại đơn, giờ log). */
	record Source(String kind, UUID id, String detail, Instant at) {}
	/** Điều chỉnh log của HR trong ngày: nhập tay (MANUAL) hoặc hủy (VOID). {@code punchId} là log bị tác động. */
	record Adjustment(UUID id, String kind, UUID punchId) {}
	record Day(UUID dailyId, LocalDate workDate, List<Source> sources, List<Adjustment> adjustments) {}
	/** {@code snapshotId} là bản ghi bảng công tháng đã đóng băng của nhân viên. */
	record Month(UUID snapshotId, UUID employeeId, List<Day> days) {}

	String PUNCH = "PUNCH";
	String REQUEST = "REQUEST";
	String ROSTER = "ROSTER";
	String MANUAL = "MANUAL";
	String VOID = "VOID";

	/** Bảng công tháng đã chốt của các nhân viên; nhân viên không có dòng chốt bị bỏ qua; tháng chưa chốt trả rỗng. */
	List<Month> month(UUID tenantId, int year, int month, Collection<UUID> employeeIds);
}
