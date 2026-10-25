package vn.crewlink.workflow.internal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vn.crewlink.workflow.ApproverUnavailableException;

/** Áp dụng cho mọi controller vì module sở hữu tài liệu (nghỉ phép, giải trình công...) nộp đơn qua ApprovalGateway. */
@RestControllerAdvice
class WorkflowExceptionHandler {
	@ExceptionHandler(ApproverUnavailableException.class)
	ProblemDetail handleApproverUnavailable(ApproverUnavailableException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
				"Không tra được chuỗi người duyệt theo cây tổ chức nên đơn chưa được nộp, vui lòng thử lại sau");
	}
}
