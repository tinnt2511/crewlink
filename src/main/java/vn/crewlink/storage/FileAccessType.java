package vn.crewlink.storage;

/**
 * Mức độ truy cập và bảo mật của tệp tin.
 */
public enum FileAccessType {
	/** Công khai hoàn toàn (ví dụ: avatar, logo công ty, ảnh bìa). */
	PUBLIC_READ,

	/** Yêu cầu người dùng đã đăng nhập vào hệ thống mới được xem. */
	PROTECTED,

	/** Bảo mật cao (Hợp đồng, Bảng lương, CCCD) — chỉ xem qua link có chữ ký kèm thời hạn (Signed URL/HMAC). */
	PRIVATE_SIGNED
}
