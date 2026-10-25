package vn.crewlink.workflow;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Cổng (SPI) để workflow hỏi chuỗi người duyệt theo cây tổ chức mà không phụ thuộc vào module cung cấp dữ liệu.
 * Module {@code graph} đã phụ thuộc workflow (chiếu {@link DelegationChanged}) nên chiều ngược lại phải đi qua interface
 * này, nếu không sẽ tạo vòng phụ thuộc giữa hai module.
 */
public interface ApproverResolver {
	/** Một cấp trong chuỗi: {@code approverEmployeeId} là người duyệt thực tế, {@code managerEmployeeId} là trưởng đơn vị được giao theo cây. */
	record ResolvedApprover(int level, UUID orgUnitId, UUID approverEmployeeId, UUID managerEmployeeId,
			boolean delegated, UUID delegationId) {}

	/**
	 * @return tối đa {@code levels} cấp theo thứ tự từ thấp lên cao; rỗng nếu không xác định được (nhân viên chưa thuộc đơn vị nào, không có trưởng)
	 * @throws ApproverUnavailableException nguồn dữ liệu (Neo4j) không dùng được
	 */
	List<ResolvedApprover> resolve(UUID tenantId, UUID requesterEmployeeId, LocalDate date, int levels);
}
