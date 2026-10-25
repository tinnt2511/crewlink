package vn.crewlink.iam.internal.security;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.crewlink.iam.ScopeUnavailableException;

/** Không xác định được phạm vi quản lý thì từ chối với 503, không rơi về quyền rộng hơn. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ScopeUnavailableHandler {
	@ExceptionHandler(ScopeUnavailableException.class)
	ProblemDetail unavailable(ScopeUnavailableException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Chưa xác định được phạm vi nhân viên bạn quản lý vì dịch vụ sơ đồ tổ chức tạm thời không khả dụng; vui lòng thử lại sau");
	}
}
