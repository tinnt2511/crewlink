package vn.crewlink.payroll.internal;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.payroll.PayrollPermissions;

@RestController
@RequestMapping("/api/payroll/tenants/{tenantId}")
class PayrollController {
	private final ComponentService components;
	private final PayrollRunService runs;
	PayrollController(ComponentService components, PayrollRunService runs) { this.components = components; this.runs = runs; }

	@GetMapping("/variables")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	List<VariableView> variables(@PathVariable UUID tenantId) { return PayrollVariables.ALL; }

	@GetMapping("/components")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	List<ComponentView> components(@PathVariable UUID tenantId) { return components.list(tenantId); }

	@PostMapping("/components")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('PAYROLL_CONFIGURE')")
	ComponentView createComponent(@PathVariable UUID tenantId, @Valid @RequestBody ComponentRequest request) {
		return components.create(tenantId, request);
	}

	@PostMapping("/components/{componentId}/versions")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('PAYROLL_CONFIGURE')")
	ComponentView addVersion(@PathVariable UUID tenantId, @PathVariable UUID componentId, @Valid @RequestBody VersionRequest request) {
		return components.addVersion(tenantId, componentId, request);
	}

	@PostMapping("/components/standard-template")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('PAYROLL_CONFIGURE')")
	List<ComponentView> standardTemplate(@PathVariable UUID tenantId, @Valid @RequestBody StandardTemplateRequest request) {
		return components.seedStandard(tenantId, request.effectiveFrom());
	}

	@GetMapping("/runs")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	List<RunView> runs(@PathVariable UUID tenantId) { return runs.list(tenantId); }

	/** Tạo kỳ lương nháp hoặc tính lại kỳ nháp hiện có (dry-run, PY-05). */
	@PostMapping("/runs")
	@PreAuthorize("hasAuthority('PAYROLL_RUN')")
	RunView calculate(@PathVariable UUID tenantId, @Valid @RequestBody CalculateRequest request) {
		return runs.calculate(tenantId, request);
	}

	@GetMapping("/runs/{runId}")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	RunView run(@PathVariable UUID tenantId, @PathVariable UUID runId) { return runs.get(tenantId, runId); }

	@PostMapping("/runs/{runId}/lock")
	@PreAuthorize("hasAuthority('PAYROLL_LOCK')")
	RunView lock(@PathVariable UUID tenantId, @PathVariable UUID runId) { return runs.lock(tenantId, runId); }

	@GetMapping("/runs/{runId}/payslips")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	List<PayslipRow> payslips(@PathVariable UUID tenantId, @PathVariable UUID runId) { return runs.payslips(tenantId, runId); }

	@GetMapping("/runs/{runId}/payslips/{employeeId}")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	PayslipDetail payslip(@PathVariable UUID tenantId, @PathVariable UUID runId, @PathVariable UUID employeeId) {
		return runs.detail(tenantId, runId, employeeId);
	}

	@GetMapping("/employees/{employeeId}/payslips")
	@PreAuthorize("hasAuthority('PAYROLL_READ')")
	List<PayslipDetail> ofEmployee(@PathVariable UUID tenantId, @PathVariable UUID employeeId, @RequestParam int year) {
		return runs.ofEmployee(tenantId, employeeId, year);
	}

	@GetMapping("/me/payslips")
	@PreAuthorize("hasAuthority('PAYSLIP_VIEW')")
	List<PayslipDetail> mine(@PathVariable UUID tenantId, @RequestParam int year) { return runs.mine(tenantId, year); }
}
