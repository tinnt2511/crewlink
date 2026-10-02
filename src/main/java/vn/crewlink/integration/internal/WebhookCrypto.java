package vn.crewlink.integration.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class WebhookCrypto {
	private final byte[] encryptionKey;
	private final SecureRandom random = new SecureRandom();
	WebhookCrypto(@Value("${crewlink.integration.webhook-encryption-key:}") String encoded) {
		byte[] decoded;
		try { decoded = encoded.isBlank() ? new byte[0] : Base64.getDecoder().decode(encoded); }
		catch (IllegalArgumentException ex) { decoded = new byte[0]; }
		this.encryptionKey = decoded;
	}
	String secret() {
		byte[] bytes = new byte[32]; random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
	String encrypt(String secret) {
		try {
			var key = key(); byte[] iv = new byte[12]; random.nextBytes(iv);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
			byte[] ciphertext = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
			byte[] all = new byte[iv.length + ciphertext.length];
			System.arraycopy(iv, 0, all, 0, iv.length); System.arraycopy(ciphertext, 0, all, iv.length, ciphertext.length);
			return Base64.getEncoder().encodeToString(all);
		} catch (Exception ex) { throw new IllegalStateException("Không mã hóa được khóa webhook", ex); }
	}
	String decrypt(String encoded) {
		try {
			byte[] all = Base64.getDecoder().decode(encoded);
			byte[] iv = java.util.Arrays.copyOfRange(all, 0, 12);
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
			return new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
		} catch (Exception ex) { throw new IllegalStateException("Không giải mã được khóa webhook", ex); }
	}
	String sha256(String value) {
		try { return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (Exception ex) { throw new IllegalStateException(ex); }
	}
	String hmac(String secret, String payload) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			return java.util.HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
		} catch (Exception ex) { throw new IllegalStateException(ex); }
	}
	private SecretKeySpec key() {
		if (encryptionKey.length != 32) throw new IllegalStateException("Cần cấu hình webhook-encryption-key Base64 32 byte");
		return new SecretKeySpec(encryptionKey, "AES");
	}
}
