package vn.crewlink.platform.internal.trace;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record ApiTraceView(
		UUID id,
		String traceId,
		String method,
		String path,
		int status,
		long durationMs,
		UUID userId,
		String clientIp,
		String userAgent,
		Instant occurredAt) {

	static ApiTraceView of(ApiRequestLog log) {
		return new ApiTraceView(log.getId(), log.getTraceId(), log.getHttpMethod(), log.getPath(), log.getStatus(),
				log.getDurationMs(), log.getUserId(), log.getClientIp(), log.getUserAgent(), log.getOccurredAt());
	}

	record Page(List<ApiTraceView> items, long total, int page, int size) {}
}
