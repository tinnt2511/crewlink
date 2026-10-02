package vn.crewlink.employee.internal.bankaccount;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import vn.crewlink.platform.BaseEntity;

/** Bản ghi tài khoản chi lương; hủy bằng archivedAt để giữ dấu vết đối soát. */
@Entity
@Table(name = "employee_bank_accounts")
class EmployeeBankAccount extends BaseEntity {
	@Column(name = "employee_id", nullable = false, updatable = false)
	private UUID employeeId;
	@Column(name = "encryption_id", nullable = false, updatable = false)
	private UUID encryptionId;
	@Column(name = "bank_name", nullable = false)
	private String bankName;
	@Column(name = "bank_code", length = 20)
	private String bankCode;
	@Column(name = "branch_name")
	private String branchName;
	@Column(name = "account_holder_name", nullable = false)
	private String accountHolderName;
	@Column(name = "account_number_enc", nullable = false)
	private String accountNumberEnc;
	@Column(name = "account_number_last4", nullable = false, length = 4)
	private String accountNumberLast4;
	@Column(name = "is_primary", nullable = false)
	private boolean primary;
	@Column(name = "archived_at")
	private Instant archivedAt;

	protected EmployeeBankAccount() { }

	EmployeeBankAccount(UUID employeeId, String bankName, String bankCode, String branchName,
			String accountHolderName, boolean primary) {
		this.employeeId = employeeId;
		this.encryptionId = UUID.randomUUID();
		update(bankName, bankCode, branchName, accountHolderName);
		this.primary = primary;
	}

	void update(String bankName, String bankCode, String branchName, String accountHolderName) {
		this.bankName = bankName;
		this.bankCode = bankCode;
		this.branchName = branchName;
		this.accountHolderName = accountHolderName;
	}

	void setAccountNumber(String ciphertext, String last4) {
		this.accountNumberEnc = ciphertext;
		this.accountNumberLast4 = last4;
	}

	void setPrimary(boolean primary) { this.primary = primary; }
	void archive() { archivedAt = Instant.now(); }

	public UUID getEncryptionId() { return encryptionId; }
	public UUID getEmployeeId() { return employeeId; }
	public String getBankName() { return bankName; }
	public String getBankCode() { return bankCode; }
	public String getBranchName() { return branchName; }
	public String getAccountHolderName() { return accountHolderName; }
	public String getAccountNumberEnc() { return accountNumberEnc; }
	public String getAccountNumberLast4() { return accountNumberLast4; }
	public boolean isPrimary() { return primary; }
	public Instant getArchivedAt() { return archivedAt; }
}
