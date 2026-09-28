package vn.crewlink.iam.internal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Cấu hình tạm thời: cho phép mọi request. IAM (đăng nhập số điện thoại +
 * Argon2id, JWT access/refresh xoay vòng, @PreAuthorize theo scope) chưa
 * triển khai ở Sprint 0 — xem FR-IAM-01..03. Phải thay bằng cấu hình thật
 * trước khi có endpoint xử lý dữ liệu nhạy cảm.
 */
@Configuration
class SecurityConfig {

	@Bean
	SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
		http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
		http.csrf(csrf -> csrf.disable());
		return http.build();
	}
}
