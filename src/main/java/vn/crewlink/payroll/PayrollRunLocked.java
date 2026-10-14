package vn.crewlink.payroll;

import java.util.Set;
import java.util.UUID;

/** Phát khi kỳ lương bị khóa; {@code employeeIds} là nhân viên có phiếu lương hợp lệ. Không mang số tiền. */
public record PayrollRunLocked(UUID tenantId, UUID runId, int year, int month, Set<UUID> employeeIds) {}
