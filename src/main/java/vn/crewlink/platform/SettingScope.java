package vn.crewlink.platform;

/**
 * Phạm vi tác dụng của cấu hình.
 */
public enum SettingScope {
	/** Cấu hình mặc định toàn hệ thống. */
	SYSTEM,

	/** Cấu hình áp dụng cho toàn bộ công ty / doanh nghiệp. */
	TENANT,

	/** Tùy chọn cá nhân của người dùng. */
	USER
}
