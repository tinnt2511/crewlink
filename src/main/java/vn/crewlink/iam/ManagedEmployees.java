package vn.crewlink.iam;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Cổng lấy tập nhân viên thuộc cây tổ chức của một quản lý trong khoảng ngày. Khai báo ở {@code iam} (module mà
 * attendance/leave/payroll/salary đều đã dùng) để các module đó không phải import {@code graph}, vốn đã phụ thuộc ngược
 * vào chúng qua event. {@code graph.internal} cài đặt bằng {@code ScopeQuery}.
 */
public interface ManagedEmployees {
	/** @throws ScopeUnavailableException khi không xác định được phạm vi (Neo4j lỗi) — bên gọi phải từ chối. */
	Set<UUID> of(UUID tenantId, UUID managerEmployeeId, LocalDate from, LocalDate to);
}
