package vn.crewlink.iam.internal.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.crewlink.iam.IamPermissions;
import vn.crewlink.platform.InvalidCredentialsException;
import vn.crewlink.support.AbstractIntegrationTest;

class MfaSsoIntegrationTest extends AbstractIntegrationTest {
	private static final UUID ADMIN = UUID.fromString("00000000-0000-0000-0001-000000000001");
	@Autowired TestRestTemplate rest;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder passwords;
	@Autowired MfaCipher cipher;
	@Autowired SsoService sso;
	private UUID userId, adminId;
	private String phone, token, adminToken;

	@BeforeEach
	void seed() {
		userId = UUID.randomUUID(); adminId = UUID.randomUUID();
		phone = phone(userId);
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				userId, phone, passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO users (id, phone, password_hash, status) VALUES (?, ?, ?, 'ACTIVE')",
				adminId, phone(adminId), passwords.encode("Pass@123"));
		jdbc.update("INSERT INTO permissions (id, code, name, module_name) VALUES (?, ?, ?, 'iam') ON CONFLICT (code) DO NOTHING",
				UUID.randomUUID(), IamPermissions.IAM_SSO_LINK, "Liên kết SSO");
		UUID permission = jdbc.queryForObject("SELECT id FROM permissions WHERE code = ?", UUID.class, IamPermissions.IAM_SSO_LINK);
		jdbc.update("INSERT INTO role_permissions (role_id, permission_id) VALUES (?, ?) ON CONFLICT DO NOTHING", ADMIN, permission);
		jdbc.update("INSERT INTO role_assignments (id, user_id, role_id, scope_type, valid_from) "
				+ "VALUES (?, ?, ?, 'COMPANY', ?)", UUID.randomUUID(), adminId, ADMIN, LocalDate.now().minusDays(1));
		token = login(phone).getBody().get("accessToken").toString();
		adminToken = login(phone(adminId)).getBody().get("accessToken").toString();
	}
	private String phone(UUID id) { return "09" + Math.abs(id.getLeastSignificantBits() % 100000000L); }
	private org.springframework.http.ResponseEntity<Map> login(String number) {
		return rest.postForEntity("/api/auth/login", Map.of("phone", number, "password", "Pass@123"), Map.class);
	}
	private <T> HttpEntity<T> auth(String bearer, T body) {
		HttpHeaders headers = new HttpHeaders(); headers.setBearerAuth(bearer); return new HttpEntity<>(body, headers);
	}
	private String code(long step) {
		String encrypted = jdbc.queryForObject("SELECT secret_enc FROM mfa_credentials WHERE user_id = ?", String.class, userId);
		return MfaTotp.code(cipher.decrypt(encrypted, userId), step);
	}

	@Test
	void enablesTotpThenRequiresOneTimeChallengeAndCanDisableWithPassword() {
		assertThat(rest.postForEntity("/api/auth/2fa/setup", Map.of("password", "Pass@123"), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		var setup = rest.postForEntity("/api/auth/2fa/setup", auth(token, Map.of("password", "Pass@123")), Map.class);
		assertThat(setup.getStatusCode()).as("response: %s", setup.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(setup.getBody()).containsKeys("secret", "otpauthUri");
		String encrypted = jdbc.queryForObject("SELECT secret_enc FROM mfa_credentials WHERE user_id = ?", String.class, userId);
		assertThat(encrypted).startsWith("v1:").doesNotContain(setup.getBody().get("secret").toString());
		long step = Instant.now().getEpochSecond() / 30;
		assertThat(rest.postForEntity("/api/auth/2fa/confirm", auth(token,
				Map.of("code", code(step - 1))), Void.class).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(rest.exchange("/api/auth/2fa/status", HttpMethod.GET, auth(token, null), Map.class).getBody())
				.containsEntry("enabled", true);
		var pending = login(phone);
		assertThat(pending.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
		assertThat(pending.getBody()).containsEntry("mfaRequired", true).doesNotContainKeys("accessToken", "refreshToken");
		String challenge = (String) pending.getBody().get("challengeToken");
		assertThat(rest.postForEntity("/api/auth/2fa/verify", Map.of("challengeToken", challenge, "code", "000000"),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(jdbc.queryForObject("SELECT attempts FROM mfa_challenges WHERE token_hash = ?", Integer.class,
					hash(challenge))).isEqualTo(1);
		var verified = rest.postForEntity("/api/auth/2fa/verify",
				Map.of("challengeToken", challenge, "code", code(step)), Map.class);
		assertThat(verified.getStatusCode()).as("response: %s", verified.getBody()).isEqualTo(HttpStatus.OK);
		assertThat(verified.getBody()).containsKeys("accessToken", "refreshToken");
		assertThat(rest.postForEntity("/api/auth/2fa/verify", Map.of("challengeToken", challenge, "code", code(step)),
				Map.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		var another = login(phone);
		assertThat(rest.postForEntity("/api/auth/2fa/verify", Map.of("challengeToken",
				another.getBody().get("challengeToken"), "code", code(step)), Map.class).getStatusCode())
				.isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity("/api/auth/2fa/disable", auth(verified.getBody().get("accessToken").toString(),
				Map.of("password", "Pass@123", "code", code(step + 1))), Void.class).getStatusCode())
				.isEqualTo(HttpStatus.NO_CONTENT);
		assertThat(login(phone).getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	@Test
	void rejectsInvalidSetupAndSsoExchangeIsLinkedAndSingleUse() {
		assertThat(rest.postForEntity("/api/auth/2fa/setup", auth(token, Map.of("password", "wrong")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity("/api/auth/sso/links", auth(token,
				Map.of("userId", userId, "issuer", "https://idp.example.org", "subject", "person-1")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThatThrownBy(() -> sso.prepareExchange("https://idp.example.org", "person-1"))
				.isInstanceOf(InvalidCredentialsException.class);
		var linked = rest.postForEntity("/api/auth/sso/links", auth(adminToken,
				Map.of("userId", userId, "issuer", "https://idp.example.org", "subject", "person-1")), Map.class);
		assertThat(linked.getStatusCode()).as("response: %s", linked.getBody()).isEqualTo(HttpStatus.CREATED);
		String exchangeCode = sso.prepareExchange("https://idp.example.org", "person-1");
		var exchanged = rest.postForEntity("/api/auth/sso/exchange", Map.of("code", exchangeCode), Map.class);
		assertThat(exchanged.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(exchanged.getBody()).containsKeys("accessToken", "refreshToken");
		assertThat(rest.postForEntity("/api/auth/sso/exchange", Map.of("code", exchangeCode), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(rest.postForEntity("/api/auth/sso/links", auth(adminToken,
				Map.of("userId", userId, "issuer", "https://idp.example.org", "subject", "person-1")), Map.class)
				.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(rest.exchange("/api/auth/sso/config", HttpMethod.GET, null, Map.class).getBody())
				.containsEntry("enabled", false);
	}
	private String hash(String value) {
		try { return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
				java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
		catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}
}
