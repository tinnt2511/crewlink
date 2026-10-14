package vn.crewlink.platform;

import java.util.Optional;

import org.slf4j.MDC;

/**
 * Hằng số và tiện ích truy vết request API (request tracing).
 *
 * <p>Mỗi request vào {@code /api/**} được gán một trace ID: lấy từ header
 * {@link #HEADER} nếu client gửi giá trị hợp lệ (để client/gateway nối được
 * log hai phía), ngược lại server tự sinh. Trace ID được đặt vào MDC
 * ({@link #MDC_KEY}) nên mọi dòng log trong request đều mang nó, được trả lại
 * ở response header và trong {@code ProblemDetail} khi lỗi — người dùng chỉ
 * cần gửi mã này cho đội vận hành để tra cứu.
 */
public final class RequestTracing {

	/** Header client gửi lên / server trả về chứa trace ID. */
	public static final String HEADER = "X-Request-Id";

	/** Key MDC chứa trace ID của request hiện tại. */
	public static final String MDC_KEY = "traceId";

	/** Tên property trace ID được thêm vào {@code ProblemDetail}. */
	public static final String PROBLEM_PROPERTY = "traceId";

	private RequestTracing() {}

	/** Trace ID của request đang xử lý trên thread hiện tại (nếu có). */
	public static Optional<String> currentTraceId() {
		return Optional.ofNullable(MDC.get(MDC_KEY));
	}
}
