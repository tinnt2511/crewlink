package vn.crewlink.storage;

import java.time.Instant;
import java.util.UUID;

/**
 * Metadata thông tin tệp tin đã lưu trữ trong hệ thống.
 */
public record StoredFileResponse(
		UUID id,
		UUID tenantId,
		String filename,
		String contentType,
		long sizeBytes,
		FileAccessType accessType,
		FileCategory category,
		String url,
		String thumbnailUrl,
		Instant createdAt
) {}
