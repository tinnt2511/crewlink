package vn.crewlink.roster.internal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.crewlink.roster.SwapCycleValidationUnavailableException;

@RestControllerAdvice(assignableTypes = RosterController.class)
class SwapCycleExceptionHandler {
	@ExceptionHandler(SwapCycleValidationUnavailableException.class)
	ProblemDetail validationUnavailable(SwapCycleValidationUnavailableException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Dịch vụ đồ thị chưa khả dụng; chu kỳ đổi ca chưa được xác minh");
	}
}
