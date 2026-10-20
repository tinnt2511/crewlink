package vn.crewlink.graph;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Phạm vi dữ liệu theo cây tổ chức: tập nhân viên mà một quản lý được xem trong khoảng ngày — cây con của các đơn vị
 * quản lý, gồm người điều chuyển tạm vào và loại người đã chuyển đi, theo khoảng hiệu lực của điều động và của vai trò
 * trưởng đơn vị. Module khác dùng kết quả để lọc dữ liệu của mình ({@code WHERE employee_id = ANY (?)}); Neo4j không
 * lưu dữ liệu lương/công.
 * <p>
 * Neo4j là read model nên kết quả có thể trễ so với Postgres; thay đổi cây tổ chức/điều động có hiệu lực trong ≤ 10 giây
 * (cache bị vô hiệu hóa khi projector xử lý xong event, và hết hạn tối đa sau 10 giây kể cả khi Redis lỗi lúc vô hiệu hóa).
 * Neo4j không khả dụng thì ném {@link GraphUnavailableException} để bên gọi từ chối thay vì cấp quyền rộng.
 */
public interface ScopeQuery {
	/**
	 * @param from ngày đầu (bao gồm)
	 * @param to ngày cuối (bao gồm), không trước {@code from}
	 * @return tập mã nhân viên trong phạm vi; rỗng nếu người này không quản lý đơn vị nào trong khoảng ngày
	 */
	Set<UUID> employeesManagedBy(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to);
}
