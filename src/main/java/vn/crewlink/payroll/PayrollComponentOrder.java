package vn.crewlink.payroll;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Thứ tự engine lương sẽ tính các thành phần cho kỳ kết thúc ngày {@code periodEnd}: phiên bản hiệu lực cuối kỳ của từng thành phần,
 * sắp theo phụ thuộc (DFS hậu thứ tự trên danh sách thành phần theo {@code sortOrder, code}). Cùng một logic với chạy lương.
 */
public interface PayrollComponentOrder {
	/** @return mã thành phần theo thứ tự tính; ném {@code BusinessConflictException} nếu cấu hình không hợp lệ cho kỳ đó. */
	List<String> evaluationOrder(UUID tenantId, LocalDate periodEnd);
}
