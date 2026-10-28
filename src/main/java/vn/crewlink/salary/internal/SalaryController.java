package vn.crewlink.salary.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.crewlink.salary.SalaryRecordView;
import static vn.crewlink.salary.SalaryPermissions.SALARY_READ;
import static vn.crewlink.salary.SalaryPermissions.SALARY_WRITE;

@RestController
@RequestMapping("/api/salary/tenants/{tenantId}/employees/{employeeId}/history")
class SalaryController {
	private final SalaryService service;
	SalaryController(SalaryService service) { this.service = service; }
	record SalaryRequest(@NotNull @DecimalMin(value = "0", inclusive = false, message = "Lương cơ bản phải lớn hơn 0") BigDecimal baseSalary,
		@NotNull @DecimalMin("0") BigDecimal allowance, @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
		@NotNull LocalDate effectiveFrom, @Size(max = 500) String reason) {}
	@GetMapping
	@PreAuthorize("hasAuthority('" + SALARY_READ + "')")
	List<SalaryRecordView> history(@PathVariable UUID tenantId, @PathVariable UUID employeeId) {
		return service.history(tenantId, employeeId);
	}
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + SALARY_WRITE + "')")
	SalaryRecordView add(@PathVariable UUID tenantId, @PathVariable UUID employeeId,
			@Valid @RequestBody SalaryRequest request) {
		return service.add(tenantId, employeeId, request);
	}
	@org.springframework.web.bind.annotation.DeleteMapping("/{recordId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + SALARY_WRITE + "')")
	void cancel(@PathVariable UUID tenantId, @PathVariable UUID employeeId, @PathVariable UUID recordId) {
		service.cancel(tenantId, employeeId, recordId);
	}
}
