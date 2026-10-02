package vn.crewlink.employee.internal.bankaccount;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface BankAccountRepository extends JpaRepository<EmployeeBankAccount, UUID> {
	List<EmployeeBankAccount> findByEmployeeIdAndArchivedAtIsNullOrderByCreatedAtAsc(UUID employeeId);
	Optional<EmployeeBankAccount> findByIdAndEmployeeIdAndArchivedAtIsNull(UUID id, UUID employeeId);
	Optional<EmployeeBankAccount> findByEmployeeIdAndPrimaryTrueAndArchivedAtIsNull(UUID employeeId);
}
