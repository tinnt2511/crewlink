package vn.crewlink.payroll;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Một phiên bản công thức của thành phần lương được tạo hoặc đóng hiệu lực (thêm phiên bản mới sẽ phát thêm một event
 * cho phiên bản cũ vừa đóng). {@code variables} là các biến công thức tham chiếu (mã thành phần khác hoặc biến hệ thống),
 * để consumer dựng đồ thị phụ thuộc mà không phải parse công thức.
 */
public record FormulaChanged(UUID tenantId, UUID componentId, String code, String name, String kind, UUID versionId,
		int version, String formula, List<String> variables, LocalDate effectiveFrom, LocalDate effectiveTo, Instant occurredAt) {}
