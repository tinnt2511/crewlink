package vn.crewlink.employee.internal.profile;

import static org.assertj.core.api.Assertions.*;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NationalIdCipherTest {
	@Test
	void randomizedAuthenticatedEncryptionBindsCiphertextToEmployee() {
		NationalIdCipher cipher = new NationalIdCipher(Base64.getEncoder().encodeToString(new byte[32]));
		UUID id = UUID.randomUUID();
		String encrypted = cipher.encrypt("012345678901", id);
		assertThat(encrypted).doesNotContain("012345678901").isNotEqualTo(cipher.encrypt("012345678901", id));
		assertThat(cipher.decrypt(encrypted, id)).isEqualTo("012345678901");
		assertThatThrownBy(() -> cipher.decrypt(encrypted, UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
		byte[] tampered = Base64.getDecoder().decode(encrypted.substring(3));
		tampered[tampered.length - 1] ^= 1;
		assertThatThrownBy(() -> cipher.decrypt("v1:" + Base64.getEncoder().encodeToString(tampered), id))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void missingKeyFailsClosedAndNullFieldsRemainUsable() {
		NationalIdCipher cipher = new NationalIdCipher("");
		assertThat(cipher.encrypt(null, UUID.randomUUID())).isNull();
		assertThat(cipher.decrypt(null, UUID.randomUUID())).isNull();
		assertThatThrownBy(() -> cipher.encrypt("012345678901", UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new NationalIdCipher("YWJj")).isInstanceOf(IllegalArgumentException.class);
	}
}
