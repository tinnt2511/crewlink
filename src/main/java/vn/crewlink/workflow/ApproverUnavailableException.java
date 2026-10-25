package vn.crewlink.workflow;

/** Không tra được chuỗi người duyệt theo cây tổ chức vì nguồn dữ liệu đồ thị không khả dụng. */
public class ApproverUnavailableException extends RuntimeException {
	public ApproverUnavailableException(String message, Throwable cause) { super(message, cause); }
}
