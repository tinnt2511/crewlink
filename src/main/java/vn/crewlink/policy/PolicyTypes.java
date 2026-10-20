package vn.crewlink.policy;

import java.util.Set;

/** Loại chính sách; khai báo một lần, không viết chuỗi trực tiếp. */
public final class PolicyTypes {
	public static final String SALARY = "SALARY";
	public static final String OVERTIME = "OVERTIME";
	public static final String ALLOWANCE = "ALLOWANCE";
	public static final String LEAVE = "LEAVE";
	public static final Set<String> ALL = Set.of(SALARY, OVERTIME, ALLOWANCE, LEAVE);
	private PolicyTypes() {}
}
