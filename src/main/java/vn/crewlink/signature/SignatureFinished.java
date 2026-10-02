package vn.crewlink.signature;

import java.time.Instant;
import java.util.UUID;

/** Chỉ được phát sau khi adapter CA xác minh tài liệu đã ký. */
public record SignatureFinished(UUID requestId, UUID tenantId, String documentType,
		UUID documentId, UUID signedFileId, Instant completedAt) {}
