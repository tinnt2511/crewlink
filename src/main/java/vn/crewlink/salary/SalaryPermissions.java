package vn.crewlink.salary;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class SalaryPermissions implements PermissionPatch {
	public static final String SALARY_READ = "SALARY_READ";
	public static final String SALARY_WRITE = "SALARY_WRITE";
	@Override public String module() { return "salary"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(new PermissionDefinition(SALARY_READ, "Xem lịch sử lương và phụ cấp", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(SALARY_WRITE, "Quản lý lịch sử lương và phụ cấp", Set.of(Roles.ADMIN, Roles.HR)));
	}
}
