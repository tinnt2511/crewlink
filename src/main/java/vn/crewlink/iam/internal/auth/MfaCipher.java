package vn.crewlink.iam.internal.auth;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class MfaCipher {
	private final SecretKeySpec key;
	private final SecureRandom random = new SecureRandom();
	MfaCipher(@Value("${crewlink.mfa.encryption-key:}") String encodedKey) {
		if (encodedKey.isBlank()) { key = null; return; }
		byte[] bytes = Base64.getDecoder().decode(encodedKey);
		if (bytes.length != 32) throw new IllegalArgumentException("MFA key phải có 32 byte Base64");
		key = new SecretKeySpec(bytes, "AES");
	}
	String encrypt(byte[] secret, UUID userId) {
		requireKey(); byte[] nonce = new byte[12]; random.nextBytes(nonce);
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
			cipher.updateAAD(aad(userId)); byte[] encrypted = cipher.doFinal(secret);
			return "v1:" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
					.put(nonce).put(encrypted).array());
		} catch (GeneralSecurityException ex) { throw new IllegalStateException("Không thể mã hóa MFA", ex); }
	}
	byte[] decrypt(String value, UUID userId) {
		requireKey();
		if (!value.startsWith("v1:")) throw new IllegalStateException("MFA secret không đúng phiên bản");
		byte[] payload = Base64.getDecoder().decode(value.substring(3));
		if (payload.length < 29) throw new IllegalStateException("MFA secret không hợp lệ");
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, payload, 0, 12));
			cipher.updateAAD(aad(userId)); return cipher.doFinal(payload, 12, payload.length - 12);
		} catch (GeneralSecurityException ex) { throw new IllegalStateException("Không thể giải mã MFA", ex); }
	}
	private byte[] aad(UUID id) { return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array(); }
	private void requireKey() { if (key == null) throw new IllegalStateException("Cần cấu hình CREWLINK_MFA_ENCRYPTION_KEY"); }
}
