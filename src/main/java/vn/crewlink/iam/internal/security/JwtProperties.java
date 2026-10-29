package vn.crewlink.iam.internal.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Không có giá trị mặc định cho {@code secret}: thiếu cấu hình thì app không khởi động, thay vì âm thầm
 * ký JWT bằng một khoá nằm trong source. HS256 cần tối thiểu 256 bit (32 byte).
 */
@Validated
@ConfigurationProperties(prefix = "crewlink.jwt")
public record JwtProperties(
		@NotBlank @Size(min = 32, message = "crewlink.jwt.secret phải dài tối thiểu 32 ký tự (256 bit cho HS256)") String secret,
		@NotNull Duration accessTokenTtl,
		@NotNull Duration refreshTokenTtl) {
}
