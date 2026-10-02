package vn.crewlink.signature;

import java.util.UUID;

/** Module sở hữu tài liệu gọi sau khi đã kiểm tra record và quyền ký. */
public interface SignatureGateway {
	UUID request(UUID tenantId, String documentType, UUID documentId, UUID unsignedFileId, UUID signerUserId);
}
