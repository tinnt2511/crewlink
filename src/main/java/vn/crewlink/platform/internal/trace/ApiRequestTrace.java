package vn.crewlink.platform.internal.trace;

import java.time.Instant;
import java.util.UUID;

/**
 * Snapshot bất biến của một request đã xử lý. Tách khỏi entity để filter chụp
 * dữ liệu trên thread request rồi ghi DB ở thread khác mà không giữ tham chiếu
 * tới {@code HttpServletRequest} (bị container tái sử dụng sau khi request xong).
 */
record ApiRequestTrace(
		String traceId,
		String method,
		String path,
		int status,
		long durationMs,
		UUID userId,
		String clientIp,
		String userAgent,
		Instant occurredAt) {
}
