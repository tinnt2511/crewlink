package vn.crewlink.iam.internal.security;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Đọc claim "permissions" (được {@link JwtService} nhúng vào access token)
 * thành {@link GrantedAuthority} — dùng thẳng permission code làm tên
 * authority (vd. {@code hasAuthority("EMPLOYEE_ASSIGNMENT_WRITE")}), khác
 * với hành vi mặc định của Spring Security OAuth2 resource server (map
 * claim "scope" với tiền tố "SCOPE_").
 */
@Component
public class PermissionsJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		List<String> permissions = jwt.getClaimAsStringList("permissions");
		Collection<GrantedAuthority> authorities = permissions == null
				? List.of()
				: permissions.stream().map(SimpleGrantedAuthority::new).collect(Collectors.toList());
		return new JwtAuthenticationToken(jwt, authorities);
	}
}
