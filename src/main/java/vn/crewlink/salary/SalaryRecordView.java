package vn.crewlink.salary;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record SalaryRecordView(UUID id, UUID tenantId, UUID employeeId, BigDecimal baseSalary,
		BigDecimal allowance, String currency, LocalDate effectiveFrom, LocalDate effectiveTo, String reason) {}
