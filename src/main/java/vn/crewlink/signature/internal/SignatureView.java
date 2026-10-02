package vn.crewlink.signature.internal;

import java.time.Instant;
import java.util.UUID;

record SignatureView(UUID id, UUID tenantId, String documentType, UUID documentId,
		UUID unsignedFileId, UUID signedFileId, UUID signerUserId, String providerCode,
		String unsignedSha256, String signedSha256, String status, Instant completedAt) {}
