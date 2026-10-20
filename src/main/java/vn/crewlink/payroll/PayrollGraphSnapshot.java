package vn.crewlink.payroll;

import java.util.List;
import java.util.UUID;

/** Trạng thái đầy đủ của một công ty dưới dạng event, cho job đối soát đồ thị (module graph); không chứa số tiền. */
public interface PayrollGraphSnapshot {
	/** Mọi phiên bản công thức của mọi thành phần (mỗi phiên bản một {@link FormulaChanged}, cũ trước mới sau). */
	List<FormulaChanged> formulas(UUID tenantId);

	/** Số dòng phiếu lương hợp lệ của từng kỳ ĐÃ KHÓA (kỳ khóa bất biến nên đồ thị truy vết của chúng dựng được lại bất kỳ lúc nào). */
	java.util.Map<UUID, Integer> lockedRunLineCounts(UUID tenantId);
}
