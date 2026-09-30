package vn.crewlink.employee;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;

@Component
public class EmployeePermissions implements PermissionPatch {
	public static final String EMPLOYEE_ASSIGNMENT_WRITE = "EMPLOYEE_ASSIGNMENT_WRITE";
	public static final String EMPLOYEE_ASSIGNMENT_READ = "EMPLOYEE_ASSIGNMENT_READ";
	public static final String EMPLOYEE_READ = "EMPLOYEE_READ";
	public static final String EMPLOYEE_WRITE = "EMPLOYEE_WRITE";

	@Override
	public String module() { return "employee"; }

	@Override
	public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(EMPLOYEE_ASSIGNMENT_WRITE, "Điều động nhân viên", Set.of("ADMIN", "HR", "MANAGER")),
				new PermissionDefinition(EMPLOYEE_ASSIGNMENT_READ, "Xem quá trình công tác nhân viên", Set.of("ADMIN", "HR", "MANAGER", "EMPLOYEE")),
				new PermissionDefinition(EMPLOYEE_READ, "Xem danh sách / hồ sơ nhân viên", Set.of("ADMIN", "HR", "MANAGER", "EMPLOYEE")),
				new PermissionDefinition(EMPLOYEE_WRITE, "Quản lý hồ sơ nhân viên", Set.of("ADMIN", "HR"))
		);
	}
}
