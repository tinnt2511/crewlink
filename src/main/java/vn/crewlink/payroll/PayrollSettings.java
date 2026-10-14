package vn.crewlink.payroll;

import java.util.List;
import org.springframework.stereotype.Component;
import vn.crewlink.platform.SettingKey;
import vn.crewlink.platform.SettingPatch;
import vn.crewlink.platform.SettingScope;
import vn.crewlink.platform.SettingType;

/** Mã thành phần lương dùng cho báo cáo BHXH: mỗi tenant tự đặt mã thành phần nên báo cáo cần biết dòng nào là BHXH. */
@Component
public class PayrollSettings implements SettingPatch {
	public static final SettingKey<String> BHXH_EMPLOYEE_COMPONENT = new SettingKey<>("payroll.report.bhxh_employee_component",
			String.class, "bhxh_nguoi_lao_dong", SettingScope.TENANT, SettingType.STRING,
			"Mã thành phần lương là khoản BHXH/BHYT/BHTN người lao động đóng (dùng cho báo cáo BHXH)");
	public static final SettingKey<String> BHXH_EMPLOYER_COMPONENT = new SettingKey<>("payroll.report.bhxh_employer_component",
			String.class, "bhxh_doanh_nghiep", SettingScope.TENANT, SettingType.STRING,
			"Mã thành phần lương là khoản BHXH/BHYT/BHTN doanh nghiệp đóng (dùng cho báo cáo BHXH và chi phí)");
	@Override public String module() { return "payroll"; }
	@Override public List<SettingKey<?>> settings() { return List.of(BHXH_EMPLOYEE_COMPONENT, BHXH_EMPLOYER_COMPONENT); }
}
