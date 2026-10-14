package vn.crewlink.audit;

/** Loại thực thể (aggregateType) ghi trong nhật ký audit; khai báo một lần, không viết chuỗi trực tiếp. */
public final class AuditEntityTypes {

	public static final String ATTENDANCE_PUNCH = "ATTENDANCE_PUNCH";
	public static final String ATTENDANCE_EXPLANATION = "ATTENDANCE_EXPLANATION";
	public static final String ATTENDANCE_SHIFT = "ATTENDANCE_SHIFT";
	public static final String ATTENDANCE_SCHEDULE = "ATTENDANCE_SCHEDULE";
	public static final String ATTENDANCE_MONTH = "ATTENDANCE_MONTH";
	public static final String CONTRACT_TEMPLATE = "CONTRACT_TEMPLATE";
	public static final String CONTRACT = "CONTRACT";
	public static final String SIGNATURE_REQUEST = "SIGNATURE_REQUEST";
	public static final String SALARY_RECORD = "SALARY_RECORD";
	public static final String WEBHOOK_SUBSCRIPTION = "WEBHOOK_SUBSCRIPTION";
	public static final String EMPLOYEE = "EMPLOYEE";
	public static final String LEAVE_REQUEST = "LEAVE_REQUEST";

	private AuditEntityTypes() {
	}
}
