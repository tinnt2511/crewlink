package vn.crewlink.platform.internal.trace;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import vn.crewlink.platform.RequestTracing;

/**
 * Gán trace ID, ghi access log và lưu nhật ký cho mọi request {@code /api/**}.
 *
 * <p>Chạy ngoài cùng (trước Spring Security, order -100) để cả request bị
 * từ chối 401 cũng có trace ID trong header và được ghi nhận. Vì vậy filter
 * này không tự thấy {@code SecurityContext}; user được
 * {@link TraceUserCaptureFilter} (chạy sau Security) chụp vào request attribute.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestTraceFilter extends OncePerRequestFilter {

	static final String ATTR_TRACE_ID = RequestTraceFilter.class.getName() + ".traceId";

	private static final Logger accessLog = LoggerFactory.getLogger("vn.crewlink.platform.trace.access");

	/**
	 * Chỉ nhận trace ID client gửi nếu gồm ký tự an toàn — chặn log injection
	 * (xuống dòng giả mạo log) và giá trị quá dài phình index.
	 */
	private static final Pattern VALID_TRACE_ID = Pattern.compile("[A-Za-z0-9._:-]{8,64}");
	private static final String TRACED_PREFIX = "/api/";
	private static final int MAX_PATH = 500;
	private static final int MAX_USER_AGENT = 255;
	private static final int MAX_CLIENT_IP = 64;

	private final ApiTraceRecorder recorder;
	private final boolean enabled;

	RequestTraceFilter(ApiTraceRecorder recorder, @Value("${crewlink.trace.enabled:true}") boolean enabled) {
		this.recorder = recorder;
		this.enabled = enabled;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !enabled || !pathOf(request).startsWith(TRACED_PREFIX);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String traceId = resolveTraceId(request.getHeader(RequestTracing.HEADER));
		Instant occurredAt = Instant.now();
		long start = System.nanoTime();
		request.setAttribute(ATTR_TRACE_ID, traceId);
		// Đặt header trước khi chạy chain: response có thể bị commit sớm (401/403 từ Security).
		response.setHeader(RequestTracing.HEADER, traceId);
		MDC.put(RequestTracing.MDC_KEY, traceId);
		boolean failed = false;
		try {
			chain.doFilter(request, response);
		}
		catch (IOException | ServletException | RuntimeException ex) {
			failed = true;
			throw ex;
		}
		finally {
			MDC.remove(RequestTracing.MDC_KEY);
			if (request.isAsyncStarted()) {
				// Status cuối chỉ biết khi async hoàn tất — ghi nhận ở listener.
				request.getAsyncContext().addListener(new CompletionListener(request, response, traceId, occurredAt, start));
			}
			else {
				int status = failed && response.getStatus() < 400 ? 500 : response.getStatus();
				complete(request, traceId, status, occurredAt, start);
			}
		}
	}

	private void complete(HttpServletRequest request, String traceId, int status, Instant occurredAt, long start) {
		long durationMs = (System.nanoTime() - start) / 1_000_000;
		UUID userId = (UUID) request.getAttribute(TraceUserCaptureFilter.ATTR_USER_ID);
		String method = request.getMethod();
		String path = truncate(pathOf(request), MAX_PATH);
		// Không log query string: có thể chứa dữ liệu nhạy cảm (số điện thoại, token ký...).
		accessLog.info("{} {} -> {} ({} ms) user={} traceId={}", method, path, status, durationMs,
				userId == null ? "-" : userId, traceId);
		recorder.record(new ApiRequestTrace(traceId, method, path, status, durationMs, userId,
				truncate(request.getRemoteAddr(), MAX_CLIENT_IP),
				truncate(request.getHeader("User-Agent"), MAX_USER_AGENT), occurredAt));
	}

	static String resolveTraceId(String candidate) {
		if (candidate != null && VALID_TRACE_ID.matcher(candidate).matches()) {
			return candidate;
		}
		return UUID.randomUUID().toString().replace("-", "");
	}

	private static String pathOf(HttpServletRequest request) {
		String uri = request.getRequestURI();
		String contextPath = request.getContextPath();
		return contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)
				? uri.substring(contextPath.length()) : uri;
	}

	private static String truncate(String value, int max) {
		return value == null || value.length() <= max ? value : value.substring(0, max);
	}

	private final class CompletionListener implements AsyncListener {
		private final HttpServletRequest request;
		private final HttpServletResponse response;
		private final String traceId;
		private final Instant occurredAt;
		private final long start;

		CompletionListener(HttpServletRequest request, HttpServletResponse response, String traceId,
				Instant occurredAt, long start) {
			this.request = request;
			this.response = response;
			this.traceId = traceId;
			this.occurredAt = occurredAt;
			this.start = start;
		}

		@Override
		public void onComplete(AsyncEvent event) {
			complete(request, traceId, response.getStatus(), occurredAt, start);
		}

		@Override public void onTimeout(AsyncEvent event) {}
		@Override public void onError(AsyncEvent event) {}
		@Override public void onStartAsync(AsyncEvent event) {
			event.getAsyncContext().addListener(this);
		}
	}
}
