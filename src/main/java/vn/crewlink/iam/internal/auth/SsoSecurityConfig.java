package vn.crewlink.iam.internal.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/** OAuth2 client chỉ nhận callback OIDC; API còn lại tiếp tục dùng JWT stateless. */
@Configuration
@ConditionalOnProperty(prefix = "spring.security.oauth2.client.registration.crewlink", name = "client-id")
class SsoSecurityConfig {
	@Bean
	@Order(1)
	SecurityFilterChain ssoFilterChain(HttpSecurity http, SsoService service,
			@Value("${crewlink.sso.success-redirect-uri:http://localhost:5173/login/sso}") String redirectUri) throws Exception {
		http.securityMatcher("/oauth2/**", "/login/oauth2/**")
				.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
				.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
				.oauth2Login(oauth -> oauth.successHandler(new SsoSuccessHandler(service, redirectUri)));
		return http.build();
	}
}
