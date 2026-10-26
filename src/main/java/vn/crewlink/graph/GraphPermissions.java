package vn.crewlink.graph;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.PermissionDefinition;
import vn.crewlink.iam.PermissionPatch;
import vn.crewlink.iam.Roles;

@Component
public class GraphPermissions implements PermissionPatch {
	public static final String GRAPH_ROSTER_QUERY = "GRAPH_ROSTER_QUERY";
	public static final String GRAPH_RECONCILE = "GRAPH_RECONCILE";
	public static final String GRAPH_APPROVER_QUERY = "GRAPH_APPROVER_QUERY";
	public static final String GRAPH_LINEAGE_QUERY = "GRAPH_LINEAGE_QUERY";
	public static final String GRAPH_LINEAGE_SELF = "GRAPH_LINEAGE_SELF";
	public static final String GRAPH_POLICY_QUERY = "GRAPH_POLICY_QUERY";
	public static final String GRAPH_PAYROLL_QUERY = "GRAPH_PAYROLL_QUERY";
	public static final String GRAPH_SCOPE_QUERY = "GRAPH_SCOPE_QUERY";
	public static final String GRAPH_SCOPE_SELF = "GRAPH_SCOPE_SELF";
	public static final String GRAPH_FRAUD_DETECT = "GRAPH_FRAUD_DETECT";
	public static final String GRAPH_DEVICE_QUERY = "GRAPH_DEVICE_QUERY";
	@Override public String module() { return "graph"; }
	@Override public List<PermissionDefinition> permissions() {
		return List.of(
				new PermissionDefinition(GRAPH_ROSTER_QUERY, "Gợi ý thay ca, chuỗi đổi ca vòng, báo cáo điểm đơn lẻ kỹ năng", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(GRAPH_APPROVER_QUERY, "Tìm chuỗi người duyệt động theo cây tổ chức, nghỉ phép và ủy quyền", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER)),
				new PermissionDefinition(GRAPH_LINEAGE_QUERY, "Truy vết nguồn gốc dòng lương và tác động của chỉnh sửa công", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_LINEAGE_SELF, "Xem \"Vì sao?\" (nguồn gốc) của dòng lương của chính mình", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(GRAPH_POLICY_QUERY, "Tra chính sách cụ thể nhất cho nhân viên kèm nguồn gốc (đồ thị)", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_PAYROLL_QUERY, "Xem thứ tự tính, vòng lặp và phân tích tác động của đồ thị công thức lương", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_SCOPE_QUERY, "Xem phạm vi dữ liệu theo cây tổ chức của một quản lý bất kỳ", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_SCOPE_SELF, "Xem phạm vi dữ liệu theo cây tổ chức của chính mình", Set.of(Roles.ADMIN, Roles.HR, Roles.MANAGER, Roles.EMPLOYEE)),
				new PermissionDefinition(GRAPH_FRAUD_DETECT, "Chạy phân tích đồ thị phát hiện chấm hộ/dùng chung thiết bị ngoài lịch đêm", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_DEVICE_QUERY, "Tra thiết bị chấm công được dùng bởi nhiều nhân viên trong một ngày", Set.of(Roles.ADMIN, Roles.HR)),
				new PermissionDefinition(GRAPH_RECONCILE, "Chạy đối soát PostgreSQL ↔ Neo4j", Set.of(Roles.ADMIN)));
	}
}
