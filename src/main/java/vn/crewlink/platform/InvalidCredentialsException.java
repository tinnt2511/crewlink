package vn.crewlink.platform;

/** Sai số điện thoại/mật khẩu, hoặc refresh token không hợp lệ/hết hạn/bị thu hồi. */
public class InvalidCredentialsException extends RuntimeException {

	public InvalidCredentialsException(String message) {
		super(message);
	}
}
