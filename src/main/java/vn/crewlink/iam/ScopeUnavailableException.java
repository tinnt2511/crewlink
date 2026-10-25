package vn.crewlink.iam;

/** Không xác định được phạm vi theo cây tổ chức; thao tác bị từ chối thay vì cấp quyền rộng hơn. */
public class ScopeUnavailableException extends RuntimeException {
	public ScopeUnavailableException(String message, Throwable cause) { super(message, cause); }
}
