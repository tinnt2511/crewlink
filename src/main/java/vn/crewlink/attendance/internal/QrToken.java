package vn.crewlink.attendance.internal;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Mã QR động của kiosk: `v1.<kioskId>.<cửa sổ 30s>.<mac>`. Mã tự hết hạn khi cửa sổ trôi qua nên ảnh chụp cũ vô dụng;
 * máy chủ chỉ nhận cửa sổ hiện tại và liền trước (tối đa ~60 giây) để chịu độ trễ quét/mạng. Khóa ký dẫn xuất từ khóa gốc,
 * id kiosk và key_version nên xoay key (tăng version) làm mọi mã đã phát mất hiệu lực mà không cần lưu bí mật ký.
 */
final class QrToken {
	static final int WINDOW_SECONDS = 30;
	private static final int MAC_BYTES = 16;
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
	record Parsed(UUID kioskId, long window, byte[] mac) {}
	private QrToken() {}

	static long windowOf(Instant at) { return Math.floorDiv(at.getEpochSecond(), WINDOW_SECONDS); }
	static long secondsLeft(Instant at) { return WINDOW_SECONDS - Math.floorMod(at.getEpochSecond(), WINDOW_SECONDS); }

	static String issue(byte[] masterKey, UUID kioskId, int keyVersion, long window) {
		return "v1." + kioskId + "." + window + "." + B64.encodeToString(mac(masterKey, kioskId, keyVersion, window));
	}

	/** @throws IllegalArgumentException khi không đúng định dạng (chưa kiểm chữ ký). */
	static Parsed parse(String token) {
		if (token == null || token.length() > 200) throw new IllegalArgumentException("Mã QR không hợp lệ");
		String[] parts = token.trim().split("\\.");
		if (parts.length != 4 || !parts[0].equals("v1")) throw new IllegalArgumentException("Mã QR không hợp lệ");
		try {
			return new Parsed(UUID.fromString(parts[1]), Long.parseLong(parts[2]), Base64.getUrlDecoder().decode(parts[3]));
		} catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Mã QR không hợp lệ"); }
	}

	/** Đúng chữ ký và nằm trong cửa sổ hiện tại hoặc liền trước. So sánh hằng thời gian để không lộ MAC. */
	static boolean valid(byte[] masterKey, Parsed parsed, int keyVersion, Instant now) {
		long current = windowOf(now);
		if (parsed.window() != current && parsed.window() != current - 1) return false;
		return MessageDigest.isEqual(parsed.mac(), mac(masterKey, parsed.kioskId(), keyVersion, parsed.window()));
	}

	private static byte[] mac(byte[] masterKey, UUID kioskId, int keyVersion, long window) {
		byte[] subKey = hmac(masterKey, ("kiosk|" + kioskId + "|" + keyVersion).getBytes(StandardCharsets.UTF_8));
		return Arrays.copyOf(hmac(subKey, ("qr|" + kioskId + "|" + window).getBytes(StandardCharsets.UTF_8)), MAC_BYTES);
	}
	private static byte[] hmac(byte[] key, byte[] data) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac.doFinal(data);
		} catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
	}
}
