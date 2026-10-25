package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.crewlink.platform.BaseEntity;

@Entity
@Table(name = "payroll_payslips")
class Payslip extends BaseEntity {
	@Column(name = "run_id", nullable = false) private UUID runId;
	@Column(name = "tenant_id", nullable = false) private UUID tenantId;
	@Column(name = "employee_id", nullable = false) private UUID employeeId;
	@Column(nullable = false, length = 10) private String status;
	@Column(name = "error_message", length = 1000) private String errorMessage;
	@Column(length = 500) private String note;
	@Column(nullable = false) private BigDecimal gross;
	@Column(nullable = false) private BigDecimal deductions;
	@Column(nullable = false) private BigDecimal net;
	@Column(name = "previous_net") private BigDecimal previousNet;
	@Column(name = "variance_percent") private BigDecimal variancePercent;
	/** Nguồn gốc chính sách (loại → chính sách thắng và cấp gán) đã dùng để tính phiếu, để giải thích được vì sao con số ra như vậy. */
	@JdbcTypeCode(SqlTypes.JSON) @Column(name = "policy_sources", columnDefinition = "jsonb") private Map<String, Map<String, Object>> policySources;
	protected Payslip() {}
	static Payslip ok(UUID runId, UUID tenantId, UUID employeeId, BigDecimal gross, BigDecimal deductions, String note,
			Map<String, Map<String, Object>> policySources) {
		Payslip p = new Payslip(runId, tenantId, employeeId, "OK");
		p.policySources = policySources;
		p.gross = gross; p.deductions = deductions; p.net = gross.subtract(deductions); p.note = note;
		return p;
	}
	static Payslip error(UUID runId, UUID tenantId, UUID employeeId, String message) {
		Payslip p = new Payslip(runId, tenantId, employeeId, "ERROR");
		p.errorMessage = message.length() > 1000 ? message.substring(0, 1000) : message;
		return p;
	}
	private Payslip(UUID runId, UUID tenantId, UUID employeeId, String status) {
		this.runId = runId; this.tenantId = tenantId; this.employeeId = employeeId; this.status = status;
		gross = BigDecimal.ZERO; deductions = BigDecimal.ZERO; net = BigDecimal.ZERO;
	}
	void compareWith(BigDecimal previousNet, BigDecimal variancePercent) {
		this.previousNet = previousNet; this.variancePercent = variancePercent;
	}
	UUID getRunId() { return runId; }
	UUID getEmployeeId() { return employeeId; }
	String getStatus() { return status; }
	String getErrorMessage() { return errorMessage; }
	String getNote() { return note; }
	BigDecimal getGross() { return gross; }
	BigDecimal getDeductions() { return deductions; }
	BigDecimal getNet() { return net; }
	BigDecimal getPreviousNet() { return previousNet; }
	BigDecimal getVariancePercent() { return variancePercent; }
	Map<String, Map<String, Object>> getPolicySources() { return policySources; }
}
