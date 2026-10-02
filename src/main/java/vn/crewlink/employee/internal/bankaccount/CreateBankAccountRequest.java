package vn.crewlink.employee.internal.bankaccount;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record CreateBankAccountRequest(
		@NotBlank @Size(max = 255) String bankName,
		@Size(max = 20) String bankCode,
		@Size(max = 255) String branchName,
		@NotBlank @Size(max = 255) String accountHolderName,
		@NotBlank @Pattern(regexp = "[A-Za-z0-9]{4,34}") String accountNumber,
		Boolean primary) {
}
