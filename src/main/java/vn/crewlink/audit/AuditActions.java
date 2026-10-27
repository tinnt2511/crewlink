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
	public static final String CALCULATED = "CALCULATED";
	public static final String DELETED = "DELETED";
	public static final String EXPORTED = "EXPORTED";
	public static final String KEY_ROTATED = "KEY_ROTATED";
	public static final String LOCKED = "LOCKED";
	public static final String MANAGER_CONFIRMED = "MANAGER_CONFIRMED";
	public static final String MANUAL_CREATED = "MANUAL_CREATED";
	public static final String MAPPED = "MAPPED";
	public static final String RECALCULATED = "RECALCULATED";
	public static final String RETURNED = "RETURNED";
	public static final String TEAM_CONFIRMED = "TEAM_CONFIRMED";
	public static final String VERSION_ADDED = "VERSION_ADDED";
	public static final String VOIDED = "VOIDED";
	public static final String CANCELED = "CANCELED";
	public static final String DOWNLOADED = "DOWNLOADED";
	public static final String PINNED = "PINNED";
	public static final String UNPINNED = "UNPINNED";
	public static final String HIDDEN = "HIDDEN";
	public static final String UNHIDDEN = "UNHIDDEN";
	public static final String WITHDRAWN = "WITHDRAWN";
	public static final String APPROVED = "APPROVED";
	public static final String REJECTED = "REJECTED";
	public static final String PUBLISHED = "PUBLISHED";
	public static final String ARCHIVED = "ARCHIVED";

	private AuditActions() {
	}
}
