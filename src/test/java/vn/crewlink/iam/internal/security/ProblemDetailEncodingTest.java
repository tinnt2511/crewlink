package vn.crewlink.iam.internal.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;

import tools.jackson.databind.ObjectMapper;

class ProblemDetailEncodingTest {
	private final ObjectMapper mapper = new ObjectMapper();

	@Test
	void forbiddenResponsePreservesVietnameseInUtf8() throws Exception {
		var response = new MockHttpServletResponse();
		new ProblemDetailAccessDeniedHandler(mapper).handle(new MockHttpServletRequest(), response,
				new AccessDeniedException("denied"));
		assertResponse(response, 403, "Không đủ quyền thực hiện thao tác này");
	}

	@Test
	void unauthorizedResponsePreservesVietnameseInUtf8() throws Exception {
		var response = new MockHttpServletResponse();
		new ProblemDetailAuthenticationEntryPoint(mapper).commence(new MockHttpServletRequest(), response,
				new BadCredentialsException("missing"));
		assertResponse(response, 401, "Thiếu hoặc sai access token");
	}

	private void assertResponse(MockHttpServletResponse response, int status, String detail) {
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
		var body = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
		assertThat(mapper.readTree(body).get("detail").asText()).isEqualTo(detail);
	}
}
