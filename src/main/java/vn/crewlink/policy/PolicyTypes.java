package vn.crewlink.policy;

import java.util.Map;
import java.util.Set;

/** Loại chính sách; khai báo một lần, không viết chuỗi trực tiếp. */
public final class PolicyTypes {
	public static final String SALARY = "SALARY";
	public static final String OVERTIME = "OVERTIME";
	public static final String ALLOWANCE = "ALLOWANCE";
	public static final String LEAVE = "LEAVE";
	public static final Set<String> ALL = Set.of(SALARY, OVERTIME, ALLOWANCE, LEAVE);
	/** Khóa hợp lệ trong {@code value} của từng loại; engine lương và quỹ phép chỉ đọc đúng các khóa này. */
	public static final Map<String, Set<String>> VALUE_KEYS = Map.of(
			SALARY, Set.of("multiplier"),
			OVERTIME, Set.of("weekdayMultiplier", "restDayMultiplier", "holidayMultiplier"),
			ALLOWANCE, Set.of("amount"),
			LEAVE, Set.of("annualDays", "seniorityYearsPerBonus", "carryoverMaxDays", "carryoverExpiryMonth"));
	private PolicyTypes() {}
}
