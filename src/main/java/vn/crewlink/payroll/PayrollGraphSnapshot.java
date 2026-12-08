package vn.crewlink.payroll;

import java.util.List;
import java.util.UUID;

/** Công thức lương của một công ty cho module graph (thứ tự tính, vòng lặp, tác động, truy vết); không chứa số tiền. */
public interface PayrollGraphSnapshot {
	/** Mọi phiên bản công thức của mọi thành phần (mỗi phiên bản một {@link FormulaChanged}, cũ trước mới sau). */
	List<FormulaChanged> formulas(UUID tenantId);
}
