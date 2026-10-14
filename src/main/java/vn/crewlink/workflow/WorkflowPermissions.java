package vn.crewlink.workflow;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.Roles;
import vn.crewlink.iam.PermissionPatch;

@Component
public class WorkflowPermissions implements PermissionPatch {
	public static final String WORKFLOW_CONFIGURE = "WORKFLOW_CONFIGURE";
	public static final String WORKFLOW_SUBMIT = "WORKFLOW_SUBMIT";
	public static final String WORKFLOW_APPROVE = "WORKFLOW_APPROVE";
	public static final String WORKFLOW_READ = "WORKFLOW_READ";
	public static final String WORKFLOW_DELEGATE = "WORKFLOW_DELEGATE";
	@Override public String module() { return "workflow"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(WORKFLOW_CONFIGURE, "Cấu hình luồng phê duyệt", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(WORKFLOW_SUBMIT, "Gửi yêu cầu phê duyệt", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(WORKFLOW_APPROVE, "Phê duyệt yêu cầu", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(WORKFLOW_READ, "Xem yêu cầu và lịch sử phê duyệt", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(WORKFLOW_DELEGATE, "Ủy quyền phê duyệt", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER))
		);
	}
}
