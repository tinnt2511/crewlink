package vn.crewlink.storage.internal.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

import vn.crewlink.platform.RequestTracing;
import vn.crewlink.storage.internal.provider.StorageObjectNotFoundException;
import vn.crewlink.storage.internal.provider.StorageUnavailableException;

/** Đưa lỗi kho lưu trữ về ProblemDetail thay vì trang lỗi 500 mặc định. */
@RestControllerAdvice(basePackageClasses = StorageController.class)
class StorageExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(StorageExceptionHandler.class);

	@ExceptionHandler(StorageObjectNotFoundException.class)
	ProblemDetail notFound(StorageObjectNotFoundException ex) {
		log.warn("[trace={}] {}", trace(), ex.getMessage());
		return problem(HttpStatus.NOT_FOUND, "Tệp không tồn tại trong kho lưu trữ");
	}

	@ExceptionHandler(StorageUnavailableException.class)
	ProblemDetail unavailable(StorageUnavailableException ex) {
		log.error("[trace={}] Kho lưu trữ không khả dụng", trace(), ex);
		return problem(HttpStatus.SERVICE_UNAVAILABLE, "Kho lưu trữ tạm thời không khả dụng, vui lòng thử lại sau");
	}

	@ExceptionHandler(ResponseStatusException.class)
	ProblemDetail status(ResponseStatusException ex) {
		return problem(HttpStatus.valueOf(ex.getStatusCode().value()), ex.getReason() == null ? ex.getMessage() : ex.getReason());
	}

	private static String trace() { return RequestTracing.currentTraceId().orElse("-"); }

	private static ProblemDetail problem(HttpStatus status, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		RequestTracing.currentTraceId().ifPresent(id -> problem.setProperty(RequestTracing.PROBLEM_PROPERTY, id));
		return problem;
	}
}
