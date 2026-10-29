package vn.crewlink.storage.internal.provider;

/** Không kết nối/đọc được kho lưu trữ (S3, đĩa lỗi...). */
public class StorageUnavailableException extends RuntimeException {
	public StorageUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
