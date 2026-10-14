package vn.crewlink.platform;

import org.springframework.dao.DataIntegrityViolationException;

import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(IllegalArgumentException.class)
	ProblemDetail handleBadRequest(IllegalArgumentException ex) {
		return problem(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	@ExceptionHandler(BusinessConflictException.class)
	ProblemDetail handleBusinessConflict(BusinessConflictException ex) {
		return problem(HttpStatus.CONFLICT, ex.getMessage());
	}

	@ExceptionHandler(DataIntegrityViolationException.class)
	ProblemDetail handleConflict(DataIntegrityViolationException ex) {
		return problem(HttpStatus.CONFLICT, "Dữ liệu trùng hoặc đang được tham chiếu");
	}

	@ExceptionHandler(NoSuchElementException.class)
	ProblemDetail handleNotFound(NoSuchElementException ex) {
		return problem(HttpStatus.NOT_FOUND, ex.getMessage());
	}

	@ExceptionHandler(InvalidCredentialsException.class)
	ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
		return problem(HttpStatus.UNAUTHORIZED, ex.getMessage());
	}

	/**
	 * Gắn trace ID vào body lỗi: người dùng thường chỉ chụp màn hình thông báo
	 * lỗi chứ không xem response header, nên đưa mã tra cứu vào ngay body.
	 */
	private static ProblemDetail problem(HttpStatus status, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		RequestTracing.currentTraceId().ifPresent(id -> problem.setProperty(RequestTracing.PROBLEM_PROPERTY, id));
		return problem;
	}
}
