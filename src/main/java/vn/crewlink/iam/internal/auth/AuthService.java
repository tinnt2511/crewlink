package vn.crewlink.iam.internal.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import vn.crewlink.iam.internal.role.Permission;
import vn.crewlink.iam.internal.role.RoleAssignment;
import vn.crewlink.iam.internal.role.RoleAssignmentRepository;
import vn.crewlink.iam.internal.role.RoleRepository;
import vn.crewlink.iam.internal.security.JwtService;
import vn.crewlink.iam.internal.user.User;
import vn.crewlink.iam.internal.user.UserRepository;
import vn.crewlink.platform.InvalidCredentialsException;

/**
 * Đăng nhập số điện thoại + mật khẩu (Argon2id), JWT access 15 phút +
 * refresh token xoay vòng (FR-IAM-03).
 */
@Service
class AuthService {

	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	private final UserRepository userRepository;
	private final RoleRepository roleRepository;
	private final RoleAssignmentRepository roleAssignmentRepository;
	private final RefreshTokenRepository refreshTokenRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final RefreshTokenReuseGuard refreshTokenReuseGuard;
	private final MfaService mfaService;

	AuthService(UserRepository userRepository, RoleRepository roleRepository,
			RoleAssignmentRepository roleAssignmentRepository, RefreshTokenRepository refreshTokenRepository,
			PasswordEncoder passwordEncoder, JwtService jwtService, RefreshTokenReuseGuard refreshTokenReuseGuard,
			MfaService mfaService) {
		this.userRepository = userRepository;
		this.roleRepository = roleRepository;
		this.roleAssignmentRepository = roleAssignmentRepository;
		this.refreshTokenRepository = refreshTokenRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
		this.refreshTokenReuseGuard = refreshTokenReuseGuard;
		this.mfaService = mfaService;
	}

	@Transactional
	Object login(LoginRequest request) {
		User user = userRepository.findByPhone(request.phone())
				.orElseThrow(() -> new InvalidCredentialsException("Sai số điện thoại hoặc mật khẩu"));

		if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
			throw new InvalidCredentialsException("Sai số điện thoại hoặc mật khẩu");
		}

		return completePrimaryAuthentication(user);
	}

	Object completePrimaryAuthentication(User user) {
		return mfaService.enabled(user.getId()) ? mfaService.issueChallenge(user) : issueTokenPair(user);
	}

	@Transactional
	TokenPairResponse refresh(RefreshRequest request) {
		String hash = hash(request.refreshToken());
		RefreshToken current = refreshTokenRepository.findByTokenHash(hash)
				.orElseThrow(() -> new InvalidCredentialsException("Refresh token không hợp lệ"));

		if (current.getRevokedAt() != null) {
			if (current.getReplacedById() != null) {
				// Token đã được xoay vòng trước đó mà vẫn bị đem dùng lại: dấu hiệu bị
				// đánh cắp — thu hồi toàn bộ refresh token còn sống của user này.
				refreshTokenReuseGuard.revokeAllActiveTokens(current.getUserId());
			}
			throw new InvalidCredentialsException("Refresh token đã bị thu hồi");
		}

		if (!current.isUsable(Instant.now())) {
			throw new InvalidCredentialsException("Refresh token đã hết hạn");
		}

		User user = userRepository.findById(current.getUserId())
				.orElseThrow(() -> new InvalidCredentialsException("Refresh token không hợp lệ"));

		TokenPairResponse newTokens = issueTokenPair(user);

		RefreshToken newToken = refreshTokenRepository.findByTokenHash(hash(newTokens.refreshToken())).orElseThrow();
		current.markReplacedBy(newToken.getId());
		refreshTokenRepository.save(current);

		return newTokens;
	}

	@Transactional
	void logout(RefreshRequest request) {
		refreshTokenRepository.findByTokenHash(hash(request.refreshToken())).ifPresent(RefreshToken::revoke);
	}

	TokenPairResponse issueTokenPair(User user) {
		Set<String> permissions = resolvePermissions(user.getId());
		String accessToken = jwtService.generateAccessToken(user, permissions);

		String rawRefreshToken = generateRefreshTokenValue();
		RefreshToken refreshToken = new RefreshToken(user.getId(), hash(rawRefreshToken),
				Instant.now().plus(jwtService.refreshTokenTtl()));
		refreshTokenRepository.save(refreshToken);

		return TokenPairResponse.bearer(accessToken, rawRefreshToken, jwtService.accessTokenTtlSeconds());
	}

	private Set<String> resolvePermissions(UUID userId) {
		List<RoleAssignment> assignments = roleAssignmentRepository.findActiveByUserId(userId);
		List<UUID> roleIds = assignments.stream().map(RoleAssignment::getRoleId).distinct().toList();
		return roleRepository.findAllById(roleIds).stream()
				.flatMap(role -> role.getPermissions().stream())
				.map(Permission::getCode)
				.collect(Collectors.toUnmodifiableSet());
	}

	private static String generateRefreshTokenValue() {
		byte[] bytes = new byte[32];
		SECURE_RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String hash(String value) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
