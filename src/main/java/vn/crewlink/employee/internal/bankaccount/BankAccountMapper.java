package vn.crewlink.employee.internal.bankaccount;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
interface BankAccountMapper {
	@Mapping(target = "accountNumber", source = "accountNumber")
	BankAccountResponse toResponse(EmployeeBankAccount account, String accountNumber);
}
