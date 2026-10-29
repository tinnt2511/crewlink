package vn.crewlink.iam.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;

class JwtPropertiesTest {

	private static final String VALID_SECRET = "0123456789abcdef0123456789abcdef";

	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	private Set<ConstraintViolation<JwtProperties>> validate(String secret) {
		return validator.validate(new JwtProperties(secret, Duration.ofMinutes(15), Duration.ofDays(30)));
	}

	@Test
	void secretDuDaiDuocChapNhan() {
		assertThat(validate(VALID_SECRET)).isEmpty();
	}

	@Test
	void secretThieuHoacRongBiTuChoi() {
		assertThat(validate(null)).isNotEmpty();
		assertThat(validate("   ")).isNotEmpty();
	}

	@Test
	void secretNganHon256BitBiTuChoi() {
		assertThat(validate("too-short")).extracting(v -> v.getPropertyPath().toString()).contains("secret");
	}
}
