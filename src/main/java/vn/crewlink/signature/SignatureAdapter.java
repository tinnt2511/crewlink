package vn.crewlink.signature;

import java.util.Optional;
import java.util.UUID;

/** Adapter CA phải xác thực phản hồi và chữ ký trước khi trả SignedPdf. */
public interface SignatureAdapter {
	String providerCode();
	String start(UUID tenantId, byte[] document, UUID signerUserId);
	Optional<SignedPdf> pollVerified(String providerReference);
	record SignedPdf(byte[] bytes) {}
}
