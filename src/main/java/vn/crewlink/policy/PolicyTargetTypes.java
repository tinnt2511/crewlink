package vn.crewlink.policy;

import java.util.Set;

/**
 * Cấp gán chính sách. Thứ tự cụ thể nhất → chung nhất: cá nhân > vị trí > đơn vị gần nhất (đi lên cây tổ chức) > công ty.
 * Với {@link #TENANT} mã đối tượng chính là mã công ty.
 */
public final class PolicyTargetTypes {
	public static final String EMPLOYEE = "EMPLOYEE";
	public static final String POSITION = "POSITION";
	public static final String ORG_UNIT = "ORG_UNIT";
	public static final String TENANT = "TENANT";
	public static final Set<String> ALL = Set.of(EMPLOYEE, POSITION, ORG_UNIT, TENANT);
	private PolicyTargetTypes() {}
}
