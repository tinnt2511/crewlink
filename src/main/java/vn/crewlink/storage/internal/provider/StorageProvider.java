package vn.crewlink.storage.internal.provider;

import java.io.InputStream;

import org.springframework.core.io.Resource;

/**
 * Strategy interface để lưu trữ byte stream trên Local Disk hoặc Cloud Object Storage (S3 / MinIO).
 */
public interface StorageProvider {

	/**
	 * Tên loại lưu trữ (LOCAL hoặc S3).
	 */
	String getStorageType();

	/**
	 * Ghi dữ liệu vào storage.
	 */
	void write(String objectKey, InputStream inputStream, long sizeBytes, String contentType);

	/**
	 * Đọc dữ liệu từ storage dưới dạng Spring Resource.
	 */
	Resource read(String objectKey);

	/**
	 * Xóa dữ liệu khỏi storage.
	 */
	void delete(String objectKey);

	/**
	 * Kiểm tra object có tồn tại trong storage hay không.
	 */
	boolean exists(String objectKey);
}
