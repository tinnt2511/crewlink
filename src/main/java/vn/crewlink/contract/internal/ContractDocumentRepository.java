package vn.crewlink.contract.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ContractDocumentRepository extends JpaRepository<ContractDocument, UUID> {
	Optional<ContractDocument> findByIdAndTenantId(UUID id, UUID tenantId);
	List<ContractDocument> findByTenantIdAndEmployeeIdOrderByCreatedAtDesc(UUID tenantId, UUID employeeId);
	List<ContractDocument> findByTenantIdAndStatusAndEffectiveToBetween(UUID tenantId, String status,
			LocalDate from, LocalDate to);
	List<ContractDocument> findByTenantIdAndStatusInAndEffectiveToBetween(UUID tenantId, java.util.Collection<String> statuses,
			LocalDate from, LocalDate to);
}
