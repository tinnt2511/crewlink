package vn.crewlink.employee.internal.bankaccount;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.crewlink.employee.EmployeePermissions;
import vn.crewlink.employee.internal.access.EmployeeAccess;
import vn.crewlink.employee.internal.profile.EmployeeRepository;
import vn.crewlink.employee.internal.profile.NationalIdCipher;
import vn.crewlink.platform.BusinessConflictException;

@Service
class BankAccountService {
	private final BankAccountRepository accounts;
	private final EmployeeRepository employees;
	private final EmployeeAccess access;
	private final NationalIdCipher cipher;
	private final BankAccountMapper mapper;

	BankAccountService(BankAccountRepository accounts, EmployeeRepository employees,
			EmployeeAccess access, NationalIdCipher cipher, BankAccountMapper mapper) {
		this.accounts = accounts;
		this.employees = employees;
		this.access = access;
		this.cipher = cipher;
		this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	List<BankAccountResponse> list(UUID employeeId) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_READ, employeeId);
		return accounts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).stream()
				.map(a -> mapper.toResponse(a, "••••" + a.getAccountNumberLast4())).toList();
	}

	@Transactional(readOnly = true)
	BankAccountResponse get(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_READ, employeeId);
		return fullResponse(find(employeeId, id));
	}

	@Transactional
	BankAccountResponse create(UUID employeeId, CreateBankAccountRequest request) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE, employeeId);
		boolean first = accounts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).isEmpty();
		boolean primary = first || Boolean.TRUE.equals(request.primary());
		if (primary && !first) demoteCurrent(employeeId);
		String number = request.accountNumber().trim();
		EmployeeBankAccount account = new EmployeeBankAccount(employeeId,
				request.bankName().trim(), blankToNull(request.bankCode()), blankToNull(request.branchName()),
				request.accountHolderName().trim(), primary);
		account.setAccountNumber(cipher.encrypt(number, account.getEncryptionId()), last4(number));
		accounts.save(account);
		return fullResponse(account);
	}

	@Transactional
	BankAccountResponse update(UUID employeeId, UUID id, UpdateBankAccountRequest request) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE, employeeId);
		EmployeeBankAccount account = find(employeeId, id);
		account.update(request.bankName().trim(), blankToNull(request.bankCode()),
				blankToNull(request.branchName()), request.accountHolderName().trim());
		if (request.accountNumber() != null) {
			String number = request.accountNumber().trim();
			account.setAccountNumber(cipher.encrypt(number, account.getEncryptionId()), last4(number));
		}
		return fullResponse(account);
	}

	@Transactional
	BankAccountResponse makePrimary(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE, employeeId);
		EmployeeBankAccount target = find(employeeId, id);
		if (!target.isPrimary()) {
			demoteCurrent(employeeId);
			target.setPrimary(true);
		}
		return fullResponse(target);
	}

	@Transactional
	void archive(UUID employeeId, UUID id) {
		requireEmployee(EmployeePermissions.EMPLOYEE_BANK_ACCOUNT_WRITE, employeeId);
		EmployeeBankAccount account = find(employeeId, id);
		if (account.isPrimary() && accounts.findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(employeeId).size() > 1) {
			throw new BusinessConflictException("Chọn tài khoản nhận lương chính khác trước khi hủy tài khoản này");
		}
		account.archive();
	}

	private void demoteCurrent(UUID employeeId) {
		accounts.findByEmployeeIdAndPrimaryTrueAndArchivedAtIsNull(employeeId).ifPresent(current -> {
			current.setPrimary(false);
			// Partial unique index phải thấy bản ghi cũ đã hạ trước khi ghi primary mới.
			accounts.saveAndFlush(current);
		});
	}

	private void requireEmployee(String permission, UUID employeeId) {
		access.requireEmployee(permission, employeeId);
		if (!employees.existsById(employeeId)) throw new NoSuchElementException("Không tìm thấy nhân viên: " + employeeId);
	}

	private EmployeeBankAccount find(UUID employeeId, UUID id) {
		return accounts.findByIdAndEmployeeIdAndArchivedAtIsNull(id, employeeId)
				.orElseThrow(() -> new NoSuchElementException("Không tìm thấy tài khoản ngân hàng: " + id));
	}

	private BankAccountResponse fullResponse(EmployeeBankAccount account) {
		return mapper.toResponse(account, cipher.decrypt(account.getAccountNumberEnc(), account.getEncryptionId()));
	}

	private String last4(String number) { return number.substring(number.length() - 4); }
	private String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
}
