package vn.crewlink.payroll.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record ComponentRequest(@NotBlank @Pattern(regexp = "[a-z][a-z0-9_]{1,59}") String code,
		@NotBlank @Size(max = 255) String name, @NotBlank @Pattern(regexp = "EARNING|DEDUCTION|INFO") String kind,
		@Min(0) @Max(10000) Integer sortOrder, @NotBlank @Size(max = 2000) String formula, @NotNull LocalDate effectiveFrom) {}
record VersionRequest(@NotBlank @Size(max = 2000) String formula, @NotNull LocalDate effectiveFrom) {}
record StandardTemplateRequest(@NotNull LocalDate effectiveFrom) {}
record VersionView(int version, String formula, LocalDate effectiveFrom, LocalDate effectiveTo) {}
record ComponentView(UUID id, String code, String name, String kind, int sortOrder, List<VersionView> versions) {}
record VariableView(String name, String description) {}

record CalculateRequest(@NotNull @Min(2000) @Max(2100) Integer year, @NotNull @Min(1) @Max(12) Integer month,
		@DecimalMin("1") @DecimalMax("31") BigDecimal standardDays,
		@DecimalMin("0") @DecimalMax("1000") BigDecimal varianceThreshold) {}
record RunView(UUID id, int year, int month, String status, BigDecimal standardDays, BigDecimal varianceThreshold,
		int employeeCount, int errorCount, int flaggedCount, BigDecimal totalGross, BigDecimal totalDeductions,
		BigDecimal totalNet, UUID calculatedBy, Instant calculatedAt, UUID lockedBy, Instant lockedAt, List<String> warnings) {}
record PayslipRow(UUID employeeId, String employeeCode, String employeeName, String status, String errorMessage,
		String note, BigDecimal gross, BigDecimal deductions, BigDecimal net, BigDecimal previousNet,
		BigDecimal variancePercent, boolean flagged) {}
record LineView(UUID id, String componentCode, String componentName, String kind, BigDecimal value, String formula,
		int formulaVersion, Map<String, String> inputs) {}
/** Chính sách thắng của một loại tại cuối kỳ: {@code level} là cấp gán (EMPLOYEE/POSITION/ORG_UNIT/TENANT), {@code depth} là số cấp đi lên cây tổ chức. */
record PolicySourceView(String policyType, UUID policyId, String policyName, String level, UUID targetId, int depth, UUID assignmentId) {}
record PayslipDetail(UUID runId, int year, int month, String runStatus, PayslipRow summary, List<LineView> lines, List<PolicySourceView> policySources) {}
