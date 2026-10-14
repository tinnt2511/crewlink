package vn.crewlink.platform.internal.trace;

import java.io.IOException;
import java.util.UUID;

import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Chụp user đã xác thực vào request attribute cho {@link RequestTraceFilter}.
 *
 * <p>Phải chạy SAU Spring Security filter chain (order mặc định -100) — đây là
 * lúc JWT đã được giải mã; và phải tách khỏi {@link RequestTraceFilter} vì khi
 * filter ngoài cùng ghi log thì {@code SecurityContextHolder} đã bị xoá.
 * Đọc qua {@link Authentication#getName()} (= JWT subject = user id) để không
 * phụ thuộc kiểu token cụ thể của iam.
 */
@Component
@org.springframework.core.annotation.Order(0)
class TraceUserCaptureFilter extends OncePerRequestFilter {

	static final String ATTR_USER_ID = TraceUserCaptureFilter.class.getName() + ".userId";

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return request.getAttribute(RequestTraceFilter.ATTR_TRACE_ID) == null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		UUID userId = currentUserId();
		if (userId != null) {
			request.setAttribute(ATTR_USER_ID, userId);
		}
		chain.doFilter(request, response);
	}

	private static UUID currentUserId() {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
			return null;
		}
		try {
			return UUID.fromString(auth.getName());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}
}
