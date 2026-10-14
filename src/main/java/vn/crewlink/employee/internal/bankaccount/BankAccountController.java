package vn.crewlink.employee.internal.bankaccount;

import java.util.List;
import java.util.UUID;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_READ;
import static vn.crewlink.employee.EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE;

@RestController
@RequestMapping("/api/employees/{employeeId}/bank-accounts")
class BankAccountController {
	private final BankAccountService service;
	BankAccountController(BankAccountService service) { this.service = service; }

	@GetMapping
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_READ + "')")
	List<BankAccountResponse> list(@PathVariable UUID employeeId) { return service.list(employeeId); }

	@GetMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_READ + "')")
	BankAccountResponse get(@PathVariable UUID employeeId, @PathVariable UUID id) {
		return service.get(employeeId, id);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_WRITE + "')")
	BankAccountResponse create(@PathVariable UUID employeeId, @Valid @RequestBody CreateBankAccountRequest request) {
		return service.create(employeeId, request);
	}

	@PutMapping("/{id}")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_WRITE + "')")
	BankAccountResponse update(@PathVariable UUID employeeId, @PathVariable UUID id,
			@Valid @RequestBody UpdateBankAccountRequest request) {
		return service.update(employeeId, id, request);
	}

	@PutMapping("/{id}/primary")
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_WRITE + "')")
	BankAccountResponse makePrimary(@PathVariable UUID employeeId, @PathVariable UUID id) {
		return service.makePrimary(employeeId, id);
	}

	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@PreAuthorize("hasAuthority('" + EMPLOYEE_BANK_ACCOUNT_WRITE + "')")
	void archive(@PathVariable UUID employeeId, @PathVariable UUID id) { service.archive(employeeId, id); }
}
