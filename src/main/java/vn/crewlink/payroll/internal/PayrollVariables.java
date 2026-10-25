package vn.crewlink.payroll.internal;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import vn.crewlink.payroll.PayrollPolicyVariables;

/** Biến đầu vào do hệ thống cấp cho mọi công thức; tên thành phần lương không được trùng. */
final class PayrollVariables {
	/** Biến lấy từ chính sách (issue #87); ánh xạ nằm ở API công khai để phân tích tác động (#88, module graph) đọc cùng một nguồn. */
	static final List<PayrollPolicyVariables.Binding> POLICY = PayrollPolicyVariables.ALL;
	static java.util.Optional<PayrollPolicyVariables.Binding> policyBinding(String name) { return PayrollPolicyVariables.of(name); }
	private static final List<VariableView> SYSTEM = List.of(
			new VariableView("luong_cb", "Lương cơ bản hiệu lực cuối kỳ (VND)"),
			new VariableView("phu_cap", "Tổng phụ cấp hiệu lực cuối kỳ (VND)"),
			new VariableView("cong_chuan", "Số công chuẩn của kỳ (do người chạy lương nhập)"),
			new VariableView("cong_thuc_te", "Số ngày có công trong bảng công đã chốt, gồm ngày giải trình được duyệt"),
			new VariableView("gio_lam", "Tổng giờ làm trong bảng công đã chốt"),
			new VariableView("ngay_giai_trinh", "Số ngày có giải trình quên chấm được duyệt"),
			new VariableView("ngay_nghi_huong_luong", "Số ngày nghỉ hưởng lương (phép, lễ, chế độ, công tác) theo công ngày"),
			new VariableView("ngay_vang", "Số ngày vắng không phép theo công ngày"),
			new VariableView("gio_ot_thuong", "Giờ làm thêm ngày thường đã có đơn duyệt"),
			new VariableView("gio_ot_nghi", "Giờ làm thêm ngày nghỉ tuần đã có đơn duyệt"),
			new VariableView("gio_ot_le", "Giờ làm thêm ngày lễ đã có đơn duyệt"),
			new VariableView("gio_dem", "Giờ có mặt trong khung 22:00–06:00"),
			new VariableView("phut_di_muon", "Tổng phút đi muộn chưa có đơn"),
			new VariableView("phut_ve_som", "Tổng phút về sớm chưa có đơn"),
			new VariableView("tl_bhxh_nv", "Tỷ lệ BHXH người lao động (0–1), từ tham số pháp lý"),
			new VariableView("tl_bhxh_dn", "Tỷ lệ BHXH doanh nghiệp (0–1), từ tham số pháp lý"));
	static final List<VariableView> ALL = java.util.stream.Stream.concat(SYSTEM.stream(),
			POLICY.stream().map(b -> new VariableView(b.name(), b.description()))).toList();
	/** Biến lấy từ bảng công đã chốt: dòng lương dùng một trong các biến này truy vết được về bảng công. */
	static final Set<String> ATTENDANCE = Set.of("cong_thuc_te", "gio_lam", "ngay_giai_trinh", "ngay_nghi_huong_luong", "ngay_vang",
			"gio_ot_thuong", "gio_ot_nghi", "gio_ot_le", "gio_dem", "phut_di_muon", "phut_ve_som");
	private static final Set<String> NAMES = ALL.stream().map(VariableView::name).collect(Collectors.toUnmodifiableSet());
	static boolean isSystem(String name) { return NAMES.contains(name); }
	private PayrollVariables() {}
}
