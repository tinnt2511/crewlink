package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import vn.crewlink.platform.BaseEntity;

/** Mỗi dòng giữ công thức, version và giá trị biến đầu vào đã dùng để giải thích được kết quả (PY-06). */
@Entity
@Table(name = "payroll_payslip_lines")
class PayslipLine extends BaseEntity {
	@Column(name = "payslip_id", nullable = false) private UUID payslipId;
	@Column(name = "component_code", nullable = false, length = 60) private String componentCode;
	@Column(name = "component_name", nullable = false) private String componentName;
	@Column(nullable = false, length = 10) private String kind;
	@Column(nullable = false) private BigDecimal value;
	@Column(nullable = false, columnDefinition = "text") private String formula;
	@Column(name = "formula_version", nullable = false) private int formulaVersion;
	@JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") private Map<String, String> inputs;
	@Column(name = "sort_order", nullable = false) private int sortOrder;
	protected PayslipLine() {}
	PayslipLine(UUID payslipId, String code, String name, String kind, BigDecimal value, String formula,
			int formulaVersion, Map<String, String> inputs, int sortOrder) {
		this.payslipId = payslipId; this.componentCode = code; this.componentName = name; this.kind = kind;
		this.value = value; this.formula = formula; this.formulaVersion = formulaVersion; this.inputs = inputs; this.sortOrder = sortOrder;
	}
	UUID getPayslipId() { return payslipId; }
	String getComponentCode() { return componentCode; }
	String getComponentName() { return componentName; }
	String getKind() { return kind; }
	BigDecimal getValue() { return value; }
	String getFormula() { return formula; }
	int getFormulaVersion() { return formulaVersion; }
	Map<String, String> getInputs() { return inputs; }
	int getSortOrder() { return sortOrder; }
}
