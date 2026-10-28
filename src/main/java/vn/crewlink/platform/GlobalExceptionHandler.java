package vn.crewlink.platform;

import org.springframework.dao.DataIntegrityViolationException;

import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import jakarta.validation.ConstraintViolationException;
import java.util.stream.Collectors;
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

	/** Phân loại theo SQLState để lỗi nhập liệu (quá dài, thiếu, sai ràng buộc) trả 400 thay vì 409 "trùng". */
	@ExceptionHandler(DataIntegrityViolationException.class)
	ProblemDetail handleConflict(DataIntegrityViolationException ex) {
		String state = ex.getMostSpecificCause() instanceof java.sql.SQLException sql ? sql.getSQLState() : null;
		if ("22001".equals(state)) return problem(HttpStatus.BAD_REQUEST, "Giá trị nhập quá dài so với độ dài cho phép");
		if ("23502".equals(state)) return problem(HttpStatus.BAD_REQUEST, "Thiếu dữ liệu bắt buộc");
		if ("23514".equals(state)) return problem(HttpStatus.BAD_REQUEST, "Dữ liệu không thỏa ràng buộc của hệ thống");
		if ("23503".equals(state)) return problem(HttpStatus.CONFLICT, "Dữ liệu đang được tham chiếu hoặc tham chiếu không tồn tại");
		return problem(HttpStatus.CONFLICT, "Dữ liệu trùng hoặc đang được tham chiếu");
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ProblemDetail handleInvalid(MethodArgumentNotValidException ex) {
		String detail = ex.getBindingResult().getFieldErrors().stream()
				.map(error -> error.getField() + ": " + error.getDefaultMessage()).distinct().collect(Collectors.joining("; "));
		return problem(HttpStatus.BAD_REQUEST, detail.isEmpty() ? "Dữ liệu gửi lên không hợp lệ" : "Dữ liệu không hợp lệ - " + detail);
	}

	@ExceptionHandler(ConstraintViolationException.class)
	ProblemDetail handleConstraint(ConstraintViolationException ex) {
		String detail = ex.getConstraintViolations().stream()
				.map(v -> v.getPropertyPath() + ": " + v.getMessage()).distinct().collect(Collectors.joining("; "));
		return problem(HttpStatus.BAD_REQUEST, "Dữ liệu không hợp lệ - " + detail);
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ProblemDetail handleUnreadable(HttpMessageNotReadableException ex) {
		return problem(HttpStatus.BAD_REQUEST, "Nội dung yêu cầu không đúng định dạng hoặc sai kiểu dữ liệu");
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
