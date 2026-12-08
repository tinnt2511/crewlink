package vn.crewlink.graph;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Phạm vi dữ liệu theo cây tổ chức: tập nhân viên mà một quản lý được xem trong khoảng ngày — cây con của các đơn vị
 * quản lý, gồm người điều chuyển tạm vào và loại người đã chuyển đi, theo khoảng hiệu lực của điều động và của vai trò
 * trưởng đơn vị. Module khác dùng kết quả để lọc dữ liệu của mình ({@code WHERE employee_id = ANY (?)}).
 * <p>
 * Đọc thẳng Postgres nên thay đổi cây tổ chức/điều động có hiệu lực ngay, không có độ trễ đồng bộ.
 */
public interface ScopeQuery {
	/**
	 * @param from ngày đầu (bao gồm)
	 * @param to ngày cuối (bao gồm), không trước {@code from}
	 * @return tập mã nhân viên trong phạm vi; rỗng nếu người này không quản lý đơn vị nào trong khoảng ngày
	 */
	Set<UUID> employeesManagedBy(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to);
}
