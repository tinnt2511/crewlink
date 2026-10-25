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
	public static final String COMPANY_DOCUMENT = "COMPANY_DOCUMENT";
	public static final String DOCUMENT_GROUP = "DOCUMENT_GROUP";
	public static final String SIGNATURE_REQUEST = "SIGNATURE_REQUEST";
	public static final String SALARY_RECORD = "SALARY_RECORD";
	public static final String WEBHOOK_SUBSCRIPTION = "WEBHOOK_SUBSCRIPTION";
	public static final String EMPLOYEE = "EMPLOYEE";
	public static final String EMPLOYEE_ASSIGNMENT = "EMPLOYEE_ASSIGNMENT";
	public static final String LEAVE_REQUEST = "LEAVE_REQUEST";
	public static final String ATTENDANCE_DAILY = "ATTENDANCE_DAILY";
	public static final String ATTENDANCE_DISPUTE = "ATTENDANCE_DISPUTE";
	public static final String ATTENDANCE_KIOSK = "ATTENDANCE_KIOSK";
	public static final String ATTENDANCE_REVIEW = "ATTENDANCE_REVIEW";
	public static final String ATTENDANCE_SITE_WIFI = "ATTENDANCE_SITE_WIFI";
	public static final String ATTENDANCE_FRAUD_SUSPECT = "ATTENDANCE_FRAUD_SUSPECT";
	public static final String PAYROLL_COMPONENT = "PAYROLL_COMPONENT";
	public static final String PAYROLL_RUN = "PAYROLL_RUN";
	public static final String ZK_DEVICE = "ZK_DEVICE";
	public static final String ZK_PIN = "ZK_PIN";
	public static final String POLICY = "POLICY";
	public static final String POLICY_ASSIGNMENT = "POLICY_ASSIGNMENT";
	public static final String ROSTER_SKILL = "ROSTER_SKILL";
	public static final String ROSTER_LINE = "ROSTER_LINE";
	public static final String ROSTER_SKILL_PROFILE = "ROSTER_SKILL_PROFILE";
	public static final String ROSTER_POSITION_REQUIREMENT = "ROSTER_POSITION_REQUIREMENT";
	public static final String ROSTER_SLOT = "ROSTER_SLOT";
	public static final String ROSTER_SWAP_WANT = "ROSTER_SWAP_WANT";
	public static final String POST = "POST";
	public static final String BLOG = "BLOG";
	public static final String BLOG_CATEGORY = "BLOG_CATEGORY";
	public static final String CONTENT_COMMENT = "CONTENT_COMMENT";

	private AuditEntityTypes() {
	}
}
