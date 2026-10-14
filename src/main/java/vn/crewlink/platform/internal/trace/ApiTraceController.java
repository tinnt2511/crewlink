package vn.crewlink.platform.internal.trace;

import static vn.crewlink.platform.PlatformPermissions.API_TRACE_READ;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/api/platform/traces")
@Tag(name = "API Traces", description = "Tra cứu nhật ký truy vết request API của client")
class ApiTraceController {

	private static final Set<String> HTTP_METHODS = Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");
	private static final int MAX_PAGE_SIZE = 200;

	private final ApiRequestLogRepository repository;

	ApiTraceController(ApiRequestLogRepository repository) {
		this.repository = repository;
	}

	@GetMapping
	@PreAuthorize("hasAuthority('" + API_TRACE_READ + "')")
	@Operation(summary = "Tìm nhật ký request API theo trace ID, user, method, path, status, khoảng thời gian")
	ApiTraceView.Page search(
			@RequestParam(required = false) String traceId,
			@RequestParam(required = false) UUID userId,
			@RequestParam(required = false) String method,
			@RequestParam(required = false) String path,
			@RequestParam(required = false) Integer minStatus,
			@RequestParam(required = false) Integer maxStatus,
			@RequestParam(required = false) Instant from,
			@RequestParam(required = false) Instant to,
			@RequestParam(defaultValue = "0") int page,
			@RequestParam(defaultValue = "50") int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
			throw new IllegalArgumentException("page/size không hợp lệ (size tối đa " + MAX_PAGE_SIZE + ")");
		}
		String normalizedMethod = blankToNull(method);
		if (normalizedMethod != null) {
			normalizedMethod = normalizedMethod.toUpperCase(Locale.ROOT);
			if (!HTTP_METHODS.contains(normalizedMethod)) {
				throw new IllegalArgumentException("HTTP method không hợp lệ: " + method);
			}
		}
		if (minStatus != null && maxStatus != null && minStatus > maxStatus) {
			throw new IllegalArgumentException("minStatus phải nhỏ hơn hoặc bằng maxStatus");
		}
		Instant fromTime = from == null ? Instant.EPOCH : from;
		Instant toTime = to == null ? Instant.now().plus(Duration.ofDays(1)) : to;
		if (!fromTime.isBefore(toTime)) {
			throw new IllegalArgumentException("from phải trước to");
		}
		var result = repository.search(blankToNull(traceId), userId, normalizedMethod, blankToNull(path),
				minStatus, maxStatus, fromTime, toTime, PageRequest.of(page, size));
		return new ApiTraceView.Page(result.getContent().stream().map(ApiTraceView::of).toList(),
				result.getTotalElements(), result.getNumber(), result.getSize());
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
