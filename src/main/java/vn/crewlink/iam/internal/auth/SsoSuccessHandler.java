package vn.crewlink.iam.internal.auth;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import vn.crewlink.platform.InvalidCredentialsException;

class SsoSuccessHandler implements AuthenticationSuccessHandler {
	private final SsoService service;
	private final String redirectUri;
	SsoSuccessHandler(SsoService service, String redirectUri) {
		URI uri = URI.create(redirectUri);
		if (uri.getFragment() != null || !(uri.getScheme().equals("https")
				|| (uri.getScheme().equals("http") && "localhost".equals(uri.getHost()))))
			throw new IllegalArgumentException("SSO success redirect phải dùng HTTPS hoặc localhost");
		this.service = service; this.redirectUri = redirectUri;
	}
	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException, ServletException {
		if (!(authentication.getPrincipal() instanceof OidcUser user)) {
			response.sendError(HttpServletResponse.SC_FORBIDDEN); return;
		}
		String issuer = user.getIdToken().getIssuer().toString();
		String code;
		try { code = service.prepareExchange(issuer, user.getSubject()); }
		catch (InvalidCredentialsException ex) { response.sendError(HttpServletResponse.SC_FORBIDDEN); return; }
		response.sendRedirect(redirectUri + "#code=" + URLEncoder.encode(code, StandardCharsets.UTF_8));
	}
}
