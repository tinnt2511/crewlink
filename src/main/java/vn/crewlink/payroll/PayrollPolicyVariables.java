package vn.crewlink.payroll;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import vn.crewlink.policy.PolicyTypes;

/**
 * Biến công thức lấy từ chính sách hiệu lực của nhân viên (issue #87): mỗi biến khai báo loại chính sách và khóa trong {@code value}.
 * Khai báo tường minh (không suy từ tên) và công khai để engine lương và phân tích tác động của đồ thị (#88) dùng chung một ánh xạ.
 * Không có chính sách thì biến vắng mặt và công thức dùng nó báo lỗi rõ ràng, không mặc định ngầm vì sẽ đổi tiền lương mà không ai biết.
 */
public final class PayrollPolicyVariables {
	public record Binding(String name, String description, String policyType, String key) {}
	public static final List<Binding> ALL = List.of(
			new Binding("he_so_luong", "Hệ số lương theo chính sách SALARY (khóa multiplier)", PolicyTypes.SALARY, "multiplier"),
			new Binding("he_so_ot_thuong", "Hệ số làm thêm ngày thường theo chính sách OVERTIME (khóa weekdayMultiplier)", PolicyTypes.OVERTIME, "weekdayMultiplier"),
			new Binding("he_so_ot_nghi", "Hệ số làm thêm ngày nghỉ tuần theo chính sách OVERTIME (khóa restDayMultiplier)", PolicyTypes.OVERTIME, "restDayMultiplier"),
			new Binding("he_so_ot_le", "Hệ số làm thêm ngày lễ theo chính sách OVERTIME (khóa holidayMultiplier)", PolicyTypes.OVERTIME, "holidayMultiplier"),
			new Binding("phu_cap_chinh_sach", "Phụ cấp theo chính sách ALLOWANCE (khóa amount, VND)", PolicyTypes.ALLOWANCE, "amount"));
	private static final Map<String, Binding> BY_NAME = ALL.stream().collect(Collectors.toUnmodifiableMap(Binding::name, b -> b));
	/** Ràng buộc của biến nếu nó là biến chính sách; rỗng với biến hệ thống khác và mã thành phần. */
	public static Optional<Binding> of(String variable) { return Optional.ofNullable(BY_NAME.get(variable)); }
	private PayrollPolicyVariables() {}
}
