package vn.crewlink.employee.internal.bankaccount;

import java.time.Instant;
import java.util.UUID;

record BankAccountResponse(UUID id, UUID employeeId, String bankName, String bankCode,
		String branchName, String accountHolderName, String accountNumber,
		boolean primary, Instant createdAt, Instant updatedAt) {
}
