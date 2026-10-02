package vn.crewlink.iam.internal.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class MfaTotpTest {
	@Test
	void matchesRfc6238Sha1VectorAndRejectsReplayStep() {
		byte[] secret = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);
		assertThat(MfaTotp.code(secret, 1)).isEqualTo("287082");
		assertThat(MfaTotp.verify(secret, "287082", 1, -1)).isEqualTo(1);
		assertThat(MfaTotp.verify(secret, "287082", 1, 1)).isEqualTo(-1);
		assertThat(MfaTotp.verify(secret, "bad", 1, -1)).isEqualTo(-1);
	}
	@Test
	void encodesAuthenticatorSecretWithoutPadding() {
		assertThat(MfaTotp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
	}
}
