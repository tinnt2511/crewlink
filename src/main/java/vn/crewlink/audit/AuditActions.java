package vn.crewlink.audit;

/** Hành động ghi trong nhật ký audit; khai báo một lần, không viết chuỗi trực tiếp. */
public final class AuditActions {

	public static final String CREATED = "CREATED";
	public static final String SUBMITTED = "SUBMITTED";
	public static final String CLOSED = "CLOSED";
	public static final String SIGNATURE_REQUESTED = "SIGNATURE_REQUESTED";
	public static final String SIGNED = "SIGNED";
	public static final String COMPLETED = "COMPLETED";
	public static final String DISABLED = "DISABLED";
	public static final String UPDATED = "UPDATED";

	private AuditActions() {
	}
}
