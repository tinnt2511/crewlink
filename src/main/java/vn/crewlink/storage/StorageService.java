package vn.crewlink.storage;

import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.core.io.Resource;

/**
 * Public Service cho việc lưu trữ, truy xuất và quản lý tệp tin đa kênh (Local Disk / S3).
 */
public interface StorageService {

	/**
	 * Lưu trữ tệp tin từ InputStream.
	 */
	StoredFileResponse store(
			UUID tenantId,
			String filename,
			String contentType,
			InputStream inputStream,
			long sizeBytes,
			FileCategory category,
			FileAccessType accessType,
			UUID uploadedBy
	);

	/**
	 * Đọc nội dung tệp tin dưới dạng Resource (để stream về client).
	 */
	Resource loadAsResource(UUID fileId);

	/**
	 * Đọc nội dung ảnh thumbnail dưới dạng Resource.
	 */
	Resource loadThumbnailAsResource(UUID fileId);

	/**
	 * Lấy metadata của file theo ID.
	 */
	Optional<StoredFileResponse> getFile(UUID fileId);

	/** Liên kết một tệp riêng tư với hồ sơ; chỉ module sở hữu có thể xác thực hồ sơ. */
	void bind(UUID fileId, UUID tenantId, String ownerModule, UUID ownerRecordId);
	void requireRead(UUID fileId);
	void requireWrite(UUID fileId);

	/**
	 * Sinh URL truy cập có chữ ký HMAC bảo mật kèm thời gian sống (TTL).
	 */
	String generateSignedUrl(UUID fileId, Duration ttl);

	/**
	 * Xác thực chữ ký HMAC của một yêu cầu tải/xem file bảo mật.
	 */
	boolean verifySignedUrl(UUID fileId, long expiresAt, String signature);

	/**
	 * Xóa tệp tin (và thumbnail nếu có) khỏi hệ thống lưu trữ và cơ sở dữ liệu.
	 */
	void delete(UUID fileId);
}
