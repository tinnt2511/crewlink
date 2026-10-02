package vn.crewlink.iam.internal.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.iam.IamPermissions;
import vn.crewlink.iam.internal.user.User;
import vn.crewlink.iam.internal.user.UserRepository;
import vn.crewlink.platform.InvalidCredentialsException;

@Service
class SsoService {
	private static final SecureRandom RANDOM = new SecureRandom();
	private final ExternalIdentityRepository identities;
	private final SsoExchangeCodeRepository codes;
	private final UserRepository users;
	private final DataScopeService scopes;
	private final SsoIdentityMapper mapper;
	SsoService(ExternalIdentityRepository identities, SsoExchangeCodeRepository codes,
			UserRepository users, DataScopeService scopes, SsoIdentityMapper mapper) {
		this.identities = identities; this.codes = codes; this.users = users;
		this.scopes = scopes; this.mapper = mapper;
	}
	@Transactional
	SsoLinkResponse link(SsoLinkRequest request) {
		users.findById(request.userId())
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài khoản: " + request.userId()));
		if (scopes.grants(IamPermissions.IAM_SSO_LINK).stream().noneMatch(grant ->
				grant.type().equals("COMPANY") && grant.scopeId() == null)) {
			throw new org.springframework.security.access.AccessDeniedException("Cần quyền quản trị toàn hệ thống");
		}
		return mapper.toResponse(identities.save(new ExternalIdentity(request.userId(),
				request.issuer().trim(), request.subject().trim())));
	}
	@Transactional
	String prepareExchange(String issuer, String subject) {
		ExternalIdentity identity = identities.findByIssuerAndSubject(issuer, subject)
				.orElseThrow(() -> new InvalidCredentialsException("Danh tính SSO chưa được liên kết"));
		User user = users.findById(identity.getUserId()).filter(User::isActive)
				.orElseThrow(() -> new InvalidCredentialsException("Tài khoản SSO không hoạt động"));
		byte[] random = new byte[32]; RANDOM.nextBytes(random);
		String code = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
		codes.save(new SsoExchangeCode(user.getId(), hash(code), Instant.now().plusSeconds(60)));
		return code;
	}
	@Transactional
	User exchange(SsoExchangeRequest request) {
		SsoExchangeCode code = codes.findByTokenHash(hash(request.code()))
				.orElseThrow(() -> new InvalidCredentialsException("Mã trao đổi SSO không hợp lệ"));
		if (code.getUsedAt() != null || !code.getExpiresAt().isAfter(Instant.now()))
			throw new InvalidCredentialsException("Mã trao đổi SSO đã hết hiệu lực");
		User user = users.findById(code.getUserId()).filter(User::isActive)
				.orElseThrow(() -> new InvalidCredentialsException("Tài khoản SSO không hoạt động"));
		code.use(); return user;
	}
	private String hash(String value) {
		try { return Base64.getUrlEncoder().withoutPadding().encodeToString(
				MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
		catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
	}
}
