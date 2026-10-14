package vn.crewlink.employee;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class EmployeePermissions implements PermissionPatch {
	public static final String EMPLOYEE_ASSIGNMENT_WRITE = "EMPLOYEE_ASSIGNMENT_WRITE";
	public static final String EMPLOYEE_ASSIGNMENT_READ = "EMPLOYEE_ASSIGNMENT_READ";
	public static final String EMPLOYEE_READ = "EMPLOYEE_READ";
	public static final String EMPLOYEE_WRITE = "EMPLOYEE_WRITE";
	public static final String EMPLOYEE_BANK_ACCOUNT_READ = "EMPLOYEE_BANK_ACCOUNT_READ";
	public static final String EMPLOYEE_BANK_ACCOUNT_WRITE = "EMPLOYEE_BANK_ACCOUNT_WRITE";
	public static final String EMPLOYEE_EMERGENCY_CONTACT_READ = "EMPLOYEE_EMERGENCY_CONTACT_READ";
	public static final String EMPLOYEE_EMERGENCY_CONTACT_WRITE = "EMPLOYEE_EMERGENCY_CONTACT_WRITE";
	public static final String EMPLOYEE_SOCIAL_READ = "EMPLOYEE_SOCIAL_READ";
	public static final String EMPLOYEE_REPORT = "EMPLOYEE_REPORT";

	@Override
	public String module() { return "employee"; }

	@Override
	public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(EMPLOYEE_ASSIGNMENT_WRITE, "Điều động nhân viên", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(EMPLOYEE_ASSIGNMENT_READ, "Xem quá trình công tác nhân viên", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(EMPLOYEE_READ, "Xem danh sách / hồ sơ nhân viên", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(EMPLOYEE_REPORT, "Xem báo cáo nhân sự toàn công ty (biến động, nghỉ việc, cơ cấu)", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(EMPLOYEE_WRITE, "Quản lý hồ sơ nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(EMPLOYEE_BANK_ACCOUNT_READ, "Xem tài khoản ngân hàng nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(EMPLOYEE_BANK_ACCOUNT_WRITE, "Quản lý tài khoản ngân hàng nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(EMPLOYEE_EMERGENCY_CONTACT_READ, "Xem liên hệ khẩn cấp nhân viên", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(EMPLOYEE_EMERGENCY_CONTACT_WRITE, "Quản lý liên hệ khẩn cấp nhân viên", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(EMPLOYEE_SOCIAL_READ, "Xem hồ sơ Social nhân viên", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE))
		);
	}
}
