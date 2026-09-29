package vn.crewlink.iam.internal.security;

import java.time.Instant;
import java.util.Set;

import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import vn.crewlink.iam.internal.user.User;

@Component
public class JwtService {

	private static final String ISSUER = "crewlink";

	private final JwtEncoder encoder;
	private final JwtProperties properties;

	public JwtService(JwtEncoder encoder, JwtProperties properties) {
		this.encoder = encoder;
		this.properties = properties;
	}

	public String generateAccessToken(User user, Set<String> permissions) {
		Instant now = Instant.now();
		JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
				.issuer(ISSUER)
				.issuedAt(now)
				.expiresAt(now.plus(properties.accessTokenTtl()))
				.subject(user.getId().toString())
				.claim("phone", user.getPhone())
				.claim("permissions", permissions);

		if (user.getEmployeeId() != null) {
			claims.claim("employeeId", user.getEmployeeId().toString());
		}

		return encoder.encode(JwtEncoderParameters.from(claims.build())).getTokenValue();
	}

	public long accessTokenTtlSeconds() {
		return properties.accessTokenTtl().toSeconds();
	}

	public java.time.Duration refreshTokenTtl() {
		return properties.refreshTokenTtl();
	}
}
