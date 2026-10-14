package vn.crewlink.payroll;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

@Component
public class PayrollPermissions implements PermissionPatch {
	public static final String PAYROLL_READ = "PAYROLL_READ";
	public static final String PAYROLL_CONFIGURE = "PAYROLL_CONFIGURE";
	public static final String PAYROLL_RUN = "PAYROLL_RUN";
	public static final String PAYROLL_LOCK = "PAYROLL_LOCK";
	public static final String PAYROLL_REPORT = "PAYROLL_REPORT";
	public static final String PAYROLL_EXPORT = "PAYROLL_EXPORT";
	public static final String PAYSLIP_VIEW = "PAYSLIP_VIEW";
	@Override public String module() { return "payroll"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(PAYROLL_READ, "Xem bảng lương và phiếu lương toàn công ty", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(PAYROLL_CONFIGURE, "Cấu hình thành phần và công thức lương", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(PAYROLL_RUN, "Chạy và tính lại bảng lương nháp", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(PAYROLL_LOCK, "Duyệt và khóa kỳ lương", Set.of(Roles.ADMIN)),
				new PermissionDefinition(PAYROLL_REPORT, "Xem báo cáo chi phí lương và BHXH", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(PAYROLL_EXPORT, "Xuất file chuyển khoản lương (chứa số tài khoản)", Set.of(Roles.ADMIN)),
				new PermissionDefinition(PAYSLIP_VIEW, "Xem phiếu lương của chính mình", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)));
	}
}
