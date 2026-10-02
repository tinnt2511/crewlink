package vn.crewlink.employee.internal.profile;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class NationalIdCipher {
	private final SecretKeySpec key;
	private final SecureRandom random = new SecureRandom();

	NationalIdCipher(@Value("${crewlink.employee.national-id-key:}") String encodedKey) {
		if (encodedKey.isBlank()) { key = null; return; }
		byte[] bytes = Base64.getDecoder().decode(encodedKey);
		if (bytes.length != 32) throw new IllegalArgumentException("National ID key must be 32 bytes, Base64 encoded");
		key = new SecretKeySpec(bytes, "AES");
	}

	public String encrypt(String value, UUID recordId) {
		if (value == null || value.isEmpty()) return null;
		byte[] nonce = new byte[12]; random.nextBytes(nonce);
		byte[] ciphertext = crypt(Cipher.ENCRYPT_MODE, value.getBytes(StandardCharsets.UTF_8), nonce, recordId);
		return "v1:" + Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + ciphertext.length)
				.put(nonce).put(ciphertext).array());
	}

	public String decrypt(String value, UUID recordId) {
		if (value == null) return null;
		if (!value.startsWith("v1:")) throw new IllegalStateException("Unsupported national ID ciphertext version");
		byte[] payload = Base64.getDecoder().decode(value.substring(3));
		if (payload.length < 28) throw new IllegalStateException("Invalid national ID ciphertext");
		return new String(crypt(Cipher.DECRYPT_MODE, java.util.Arrays.copyOfRange(payload, 12, payload.length),
				java.util.Arrays.copyOf(payload, 12), recordId), StandardCharsets.UTF_8);
	}

	private byte[] crypt(int mode, byte[] value, byte[] nonce, UUID recordId) {
		if (key == null) throw new IllegalStateException("Configure CREWLINK_EMPLOYEE_NATIONAL_ID_KEY before accessing national IDs");
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(mode, key, new GCMParameterSpec(128, nonce));
			// Ràng buộc ciphertext với bản ghi, ngăn tráo trường mã hóa giữa các hồ sơ.
			cipher.updateAAD(recordId.toString().getBytes(StandardCharsets.UTF_8));
			return cipher.doFinal(value);
		} catch (java.security.GeneralSecurityException ex) {
			throw new IllegalStateException("Cannot process encrypted national ID", ex);
		}
	}
}
