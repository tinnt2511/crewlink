package vn.crewlink.salary.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "salary_records")
class SalaryRecord extends BaseEntity {
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(name = "base_salary", nullable = false, precision = 19, scale = 2) private BigDecimal baseSalary;
	@Column(nullable = false, precision = 19, scale = 2) private BigDecimal allowance;
	@Column(nullable = false, length = 3) private String currency;
	@Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;
	@Column(name = "effective_to") private LocalDate effectiveTo;
	@Column(length = 500) private String reason;
	protected SalaryRecord() {}
	SalaryRecord(UUID tenantId, UUID employeeId, BigDecimal baseSalary, BigDecimal allowance,
			String currency, LocalDate effectiveFrom, String reason) {
		this.tenantId = tenantId; this.employeeId = employeeId; this.baseSalary = baseSalary;
		this.allowance = allowance; this.currency = currency; this.effectiveFrom = effectiveFrom; this.reason = reason;
	}
	void closeAt(LocalDate date) { effectiveTo = date; }
	void reopen() { effectiveTo = null; }
	UUID getTenantId() { return tenantId; }
	UUID getEmployeeId() { return employeeId; }
	BigDecimal getBaseSalary() { return baseSalary; }
	BigDecimal getAllowance() { return allowance; }
	String getCurrency() { return currency; }
	LocalDate getEffectiveFrom() { return effectiveFrom; }
	LocalDate getEffectiveTo() { return effectiveTo; }
	String getReason() { return reason; }
}
