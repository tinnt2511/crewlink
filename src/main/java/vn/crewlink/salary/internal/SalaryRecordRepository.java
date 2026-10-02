package vn.crewlink.salary.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SalaryRecordRepository extends JpaRepository<SalaryRecord, UUID> {
	List<SalaryRecord> findByTenantIdAndEmployeeIdOrderByEffectiveFromDesc(UUID tenantId, UUID employeeId);
	Optional<SalaryRecord> findByTenantIdAndEmployeeIdAndEffectiveToIsNull(UUID tenantId, UUID employeeId);
}
