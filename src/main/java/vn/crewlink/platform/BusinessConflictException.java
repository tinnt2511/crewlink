package vn.crewlink.platform;

/** Xung đột quy tắc nghiệp vụ cần trả 409 thay vì lỗi dữ liệu đầu vào 400. */
public class BusinessConflictException extends RuntimeException {
	public BusinessConflictException(String message) { super(message); }
}
