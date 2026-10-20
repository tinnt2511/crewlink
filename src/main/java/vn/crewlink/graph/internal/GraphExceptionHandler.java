package vn.crewlink.graph.internal;

import vn.crewlink.graph.GraphUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {ShiftReplacementController.class, ApproverController.class, ScopeController.class, FormulaGraphController.class, PolicyGraphController.class, LineageController.class})
class GraphExceptionHandler {
	@ExceptionHandler(GraphUnavailableException.class)
	ProblemDetail handleUnavailable(GraphUnavailableException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "Dịch vụ đồ thị tạm thời không khả dụng, vui lòng thử lại sau");
	}
}
