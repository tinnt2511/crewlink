package vn.crewlink.roster;

/** Bộ xác minh chu kỳ đổi ca (đồ thị) tạm không dùng được; thuộc roster để roster không phụ thuộc ngược vào module graph. */
public class SwapCycleValidationUnavailableException extends RuntimeException {
	public SwapCycleValidationUnavailableException(String message, Throwable cause) { super(message, cause); }
}
