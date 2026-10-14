package vn.crewlink.attendance.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class QrTokenTest {
	private static final byte[] KEY = "master-key-for-tests-0123456789abcdef".getBytes(StandardCharsets.UTF_8);
	private static final Instant NOW = Instant.parse("2026-10-01T03:00:10Z");
	private final UUID kiosk = UUID.randomUUID();

	private String token(long window, int version) { return QrToken.issue(KEY, kiosk, version, window); }

	@Test void acceptsCurrentAndPreviousWindowOnly() {
		long w = QrToken.windowOf(NOW);
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w, 1)), 1, NOW)).isTrue();
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w - 1, 1)), 1, NOW)).isTrue();
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w - 2, 1)), 1, NOW)).isFalse(); // ảnh chụp cũ
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w + 1, 1)), 1, NOW)).isFalse(); // mã tương lai
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w - 2, 1)), 1, NOW.minusSeconds(60))).isTrue(); // cùng mã nhưng đúng thời điểm của nó
	}

	@Test void rotatingKeyVersionOrChangingKioskOrKeyInvalidatesTokens() {
		long w = QrToken.windowOf(NOW);
		assertThat(QrToken.valid(KEY, QrToken.parse(token(w, 1)), 2, NOW)).isFalse();
		assertThat(QrToken.valid("another-master-key-0123456789abcdef".getBytes(StandardCharsets.UTF_8), QrToken.parse(token(w, 1)), 1, NOW)).isFalse();
		String forged = QrToken.issue(KEY, UUID.randomUUID(), 1, w).split("\\.")[3];
		String[] parts = token(w, 1).split("\\.");
		assertThat(QrToken.valid(KEY, QrToken.parse(String.join(".", parts[0], parts[1], parts[2], forged)), 1, NOW)).isFalse();
	}

	@Test void tamperedWindowFailsAndMalformedTokensAreRejected() {
		long w = QrToken.windowOf(NOW);
		String[] parts = token(w - 1, 1).split("\\.");
		String shifted = String.join(".", parts[0], parts[1], String.valueOf(w), parts[3]); // sửa cửa sổ để "gia hạn" mã cũ
		assertThat(QrToken.valid(KEY, QrToken.parse(shifted), 1, NOW)).isFalse();
		for (String bad : new String[] { null, "", "x", "v1.a.b.c", "v2." + kiosk + ".1.AAAA", "v1." + kiosk + ".notanumber.AAAA", "v1." + kiosk + ".1", "a".repeat(300) })
			assertThatThrownBy(() -> QrToken.parse(bad)).as(String.valueOf(bad)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test void windowArithmeticMatchesThirtySecondRotation() {
		assertThat(QrToken.secondsLeft(Instant.parse("2026-10-01T03:00:00Z"))).isEqualTo(30);
		assertThat(QrToken.secondsLeft(Instant.parse("2026-10-01T03:00:29Z"))).isEqualTo(1);
		assertThat(QrToken.windowOf(Instant.parse("2026-10-01T03:00:30Z"))).isEqualTo(QrToken.windowOf(Instant.parse("2026-10-01T03:00:00Z")) + 1);
	}
}
