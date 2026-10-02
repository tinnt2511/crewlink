package vn.crewlink.iam.internal.auth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.iam.internal.user.User;
import vn.crewlink.iam.internal.user.UserRepository;
import vn.crewlink.platform.BusinessConflictException;
import vn.crewlink.platform.InvalidCredentialsException;

@Service
class MfaService {
	private static final SecureRandom RANDOM = new SecureRandom();
	private final MfaCredentialRepository credentials;
	private final MfaChallengeRepository challenges;
	private final UserRepository users;
	private final PasswordEncoder passwords;
	private final RefreshTokenRepository refreshTokens;
	private final MfaCipher cipher;
	MfaService(MfaCredentialRepository credentials, MfaChallengeRepository challenges,
			UserRepository users, PasswordEncoder passwords, RefreshTokenRepository refreshTokens, MfaCipher cipher) {
		this.credentials = credentials; this.challenges = challenges; this.users = users;
		this.passwords = passwords; this.refreshTokens = refreshTokens; this.cipher = cipher;
	}
	@Transactional(readOnly = true)
	boolean enabled(UUID userId) { return credentials.existsByUserIdAndEnabledTrue(userId); }
	@Transactional(readOnly = true)
	boolean myStatus() { return enabled(currentUserId()); }
	@Transactional
	MfaSetupResponse setup(MfaSetupRequest request) {
		User user = myUser();
		if (!passwords.matches(request.password(), user.getPasswordHash()))
			throw new InvalidCredentialsException("Mật khẩu không hợp lệ");
		MfaCredential credential = credentials.findWithLockByUserId(user.getId()).orElse(null);
		if (credential != null && credential.isEnabled()) throw new BusinessConflictException("MFA đã được bật");
		byte[] secret = new byte[20]; RANDOM.nextBytes(secret);
		Instant expires = Instant.now().plusSeconds(600);
		String encrypted = cipher.encrypt(secret, user.getId());
		if (credential == null) credentials.save(new MfaCredential(user.getId(), encrypted, expires));
		else credential.beginSetup(encrypted, expires);
		String base32 = MfaTotp.base32(secret);
		String account = URLEncoder.encode("CrewLink:" + user.getPhone(), StandardCharsets.UTF_8);
		String uri = "otpauth://totp/" + account + "?secret=" + base32
				+ "&issuer=CrewLink&algorithm=SHA1&digits=6&period=30";
		return new MfaSetupResponse(base32, uri, expires);
	}
	@Transactional
	void confirm(MfaCodeRequest request) {
		UUID userId = currentUserId();
		MfaCredential credential = credentials.findWithLockByUserId(userId)
				.orElseThrow(() -> new BusinessConflictException("Chưa bắt đầu thiết lập MFA"));
		if (credential.isEnabled()) throw new BusinessConflictException("MFA đã được bật");
		if (credential.getPendingExpiresAt() == null || !credential.getPendingExpiresAt().isAfter(Instant.now()))
			throw new InvalidCredentialsException("Thiết lập MFA đã hết hạn");
		long step = currentStep();
		long accepted = MfaTotp.verify(cipher.decrypt(credential.getSecretEnc(), userId), request.code(), step, -1);
		if (accepted < 0) throw new InvalidCredentialsException("Mã xác thực không hợp lệ");
		credential.enable(accepted);
		refreshTokens.findByUserIdAndRevokedAtIsNull(userId).forEach(RefreshToken::revoke);
	}
	@Transactional
	MfaChallengeResponse issueChallenge(User user) {
		byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		Instant expires = Instant.now().plusSeconds(300);
		challenges.save(new MfaChallenge(user.getId(), hash(token), expires));
		return new MfaChallengeResponse(true, token, expires);
	}
	@Transactional(noRollbackFor = InvalidCredentialsException.class)
	User verifyChallenge(MfaVerifyRequest request) {
		MfaChallenge challenge = challenges.findByTokenHash(hash(request.challengeToken()))
				.orElseThrow(() -> new InvalidCredentialsException("Thử thách MFA không hợp lệ"));
		if (challenge.getUsedAt() != null || !challenge.getExpiresAt().isAfter(Instant.now()) || challenge.getAttempts() >= 5)
			throw new InvalidCredentialsException("Thử thách MFA không còn hiệu lực");
		MfaCredential credential = credentials.findWithLockByUserId(challenge.getUserId())
				.orElseThrow(() -> new InvalidCredentialsException("MFA chưa được bật"));
		if (!credential.isEnabled()) throw new InvalidCredentialsException("MFA chưa được bật");
		long accepted = MfaTotp.verify(cipher.decrypt(credential.getSecretEnc(), credential.getUserId()),
				request.code(), currentStep(), credential.getLastVerifiedStep());
		if (accepted < 0) {
			challenge.failedAttempt();
			throw new InvalidCredentialsException("Mã xác thực không hợp lệ");
		}
		User user = users.findById(challenge.getUserId())
				.orElseThrow(() -> new InvalidCredentialsException("Tài khoản không hợp lệ"));
		if (!user.isActive()) throw new InvalidCredentialsException("Tài khoản không hoạt động");
		credential.accept(accepted); challenge.use();
		return user;
	}
	@Transactional
	void disable(MfaDisableRequest request) {
		User user = myUser();
		if (!passwords.matches(request.password(), user.getPasswordHash()))
			throw new InvalidCredentialsException("Mật khẩu không hợp lệ");
		MfaCredential credential = credentials.findWithLockByUserId(user.getId())
				.orElseThrow(() -> new BusinessConflictException("MFA chưa được bật"));
		if (!credential.isEnabled()) throw new BusinessConflictException("MFA chưa được bật");
		long accepted = MfaTotp.verify(cipher.decrypt(credential.getSecretEnc(), user.getId()),
				request.code(), currentStep(), credential.getLastVerifiedStep());
		if (accepted < 0) throw new InvalidCredentialsException("Mã xác thực không hợp lệ");
		credential.disable();
		refreshTokens.findByUserIdAndRevokedAtIsNull(user.getId()).forEach(RefreshToken::revoke);
	}
	private User myUser() {
		return users.findById(currentUserId()).filter(User::isActive)
				.orElseThrow(() -> new AccessDeniedException("Tài khoản không hoạt động"));
	}
	private UUID currentUserId() {
		var auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !auth.isAuthenticated()) throw new AccessDeniedException("Cần đăng nhập");
		try { return UUID.fromString(auth.getName()); }
		catch (IllegalArgumentException ex) { throw new AccessDeniedException("Tài khoản không hợp lệ"); }
	}
	private long currentStep() { return Instant.now().getEpochSecond() / 30; }
	private String hash(String value) {
		try { return Base64.getUrlEncoder().withoutPadding().encodeToString(
				MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}
}
