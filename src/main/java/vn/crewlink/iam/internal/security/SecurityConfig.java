package vn.crewlink.iam.internal.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * JWT bearer token (tự phát hành, xem {@link JwtConfig}/{@link JwtService});
 * authorization theo permission code trong claim "permissions" (xem
 * {@link PermissionsJwtAuthenticationConverter}). Chưa thực thi phạm vi dữ
 * liệu (scope self/org_unit/work_site/company) — xem ghi chú ở migration
 * V4 và ở package-info của module này.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

	private static final String[] PUBLIC_PATHS = {
			"/error",
			"/api/auth/**",
			"/api/storage/files/public/**",
			"/api/storage/files/signed/**",
			// Máy chấm công ZKTeco (ADMS) không có JWT; xác thực bằng số serial đã đăng ký + IP cho phép.
			"/iclock/**",
			// Màn hình kiosk QR tự xác thực bằng X-Kiosk-Key (chỉ lưu bản băm).
			"/api/kiosk/**",
			// Blog PUBLIC cho người ngoài đọc; BlogService chỉ trả bài PUBLIC đã xuất bản, còn lại 404.
			"/api/public/blogs/**",
			// Handshake WebSocket của chat: trình duyệt không gắn được header Authorization khi mở
			// WebSocket, nên JWT được kiểm tra ở khung STOMP CONNECT (ChatStompAuthInterceptor).
			"/ws", "/ws/**",
			"/actuator/health", "/actuator/health/**", "/actuator/info",
			"/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html"
	};

	@Bean
	SecurityFilterChain filterChain(HttpSecurity http, PermissionsJwtAuthenticationConverter jwtAuthenticationConverter,
			ProblemDetailAuthenticationEntryPoint authenticationEntryPoint,
			ProblemDetailAccessDeniedHandler accessDeniedHandler) throws Exception {
		http
				.csrf(csrf -> csrf.disable())
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(auth -> auth
						.requestMatchers(PUBLIC_PATHS).permitAll()
						.anyRequest().authenticated())
				.oauth2ResourceServer(oauth2 -> oauth2
						.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
				.exceptionHandling(exceptions -> exceptions
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler));

		return http.build();
	}
}
