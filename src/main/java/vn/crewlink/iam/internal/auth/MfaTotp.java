package vn.crewlink.iam.internal.auth;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** TOTP RFC 6238: HMAC-SHA1, 30 giây, sáu chữ số, cửa sổ lệch tối đa một bước. */
final class MfaTotp {
	private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
	private MfaTotp() {}
	static String base32(byte[] bytes) {
		StringBuilder value = new StringBuilder(); int buffer = 0, bits = 0;
		for (byte b : bytes) {
			buffer = (buffer << 8) | (b & 0xff); bits += 8;
			while (bits >= 5) { bits -= 5; value.append(ALPHABET.charAt((buffer >>> bits) & 31)); }
		}
		if (bits > 0) value.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
		return value.toString();
	}
	static String code(byte[] secret, long step) {
		try {
			Mac mac = Mac.getInstance("HmacSHA1"); mac.init(new SecretKeySpec(secret, "HmacSHA1"));
			byte[] digest = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
			int offset = digest[digest.length - 1] & 0x0f;
			int value = ((digest[offset] & 0x7f) << 24) | ((digest[offset + 1] & 0xff) << 16)
					| ((digest[offset + 2] & 0xff) << 8) | (digest[offset + 3] & 0xff);
			return String.format(java.util.Locale.ROOT, "%06d", value % 1_000_000);
		} catch (GeneralSecurityException ex) { throw new IllegalStateException("Không thể tạo mã TOTP", ex); }
	}
	static long verify(byte[] secret, String input, long currentStep, long lastAcceptedStep) {
		if (input == null || !input.matches("[0-9]{6}")) return -1;
		for (long step = currentStep - 1; step <= currentStep + 1; step++) {
			if (step > lastAcceptedStep && java.security.MessageDigest.isEqual(
					code(secret, step).getBytes(java.nio.charset.StandardCharsets.US_ASCII),
					input.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) return step;
		}
		return -1;
	}
}
