package vn.crewlink.payroll.internal;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Biến đầu vào do hệ thống cấp cho mọi công thức; tên thành phần lương không được trùng. */
final class PayrollVariables {
	static final List<VariableView> ALL = List.of(
			new VariableView("luong_cb", "Lương cơ bản hiệu lực cuối kỳ (VND)"),
			new VariableView("phu_cap", "Tổng phụ cấp hiệu lực cuối kỳ (VND)"),
			new VariableView("cong_chuan", "Số công chuẩn của kỳ (do người chạy lương nhập)"),
			new VariableView("cong_thuc_te", "Số ngày có công trong bảng công đã chốt, gồm ngày giải trình được duyệt"),
			new VariableView("gio_lam", "Tổng giờ làm trong bảng công đã chốt"),
			new VariableView("ngay_giai_trinh", "Số ngày có giải trình quên chấm được duyệt"),
			new VariableView("tl_bhxh_nv", "Tỷ lệ BHXH người lao động (0–1), từ tham số pháp lý"),
			new VariableView("tl_bhxh_dn", "Tỷ lệ BHXH doanh nghiệp (0–1), từ tham số pháp lý"));
	private static final Set<String> NAMES = ALL.stream().map(VariableView::name).collect(Collectors.toUnmodifiableSet());
	static boolean isSystem(String name) { return NAMES.contains(name); }
	private PayrollVariables() {}
}
