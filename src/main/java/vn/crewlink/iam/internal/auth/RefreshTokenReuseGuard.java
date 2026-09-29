package vn.crewlink.iam.internal.auth;

import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Thu hồi toàn bộ refresh token còn sống của một user khi phát hiện tái sử
 * dụng token đã xoay vòng (dấu hiệu bị lộ).
 * <p>
 * Tách riêng khỏi {@link AuthService} và chạy trong transaction MỚI
 * ({@code REQUIRES_NEW}): {@code AuthService.refresh()} ném
 * {@code InvalidCredentialsException} ngay sau khi gọi revoke, và
 * {@code @Transactional} mặc định rollback toàn bộ transaction khi có
 * RuntimeException không bắt — nếu revoke chạy trong CÙNG transaction, nó
 * sẽ bị rollback theo, vô hiệu hoá chính cơ chế phát hiện tấn công này.
 */
@Component
public class RefreshTokenReuseGuard {

	private final RefreshTokenRepository refreshTokenRepository;

	RefreshTokenReuseGuard(RefreshTokenRepository refreshTokenRepository) {
		this.refreshTokenRepository = refreshTokenRepository;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void revokeAllActiveTokens(UUID userId) {
		refreshTokenRepository.findByUserIdAndRevokedAtIsNull(userId).forEach(RefreshToken::revoke);
	}
}
