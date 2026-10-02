package vn.crewlink.contract.internal;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ContractExpiryAlertRepository extends JpaRepository<ContractExpiryAlert, UUID> {
	boolean existsByContractIdAndDueOn(UUID contractId, java.time.LocalDate dueOn);
	List<ContractExpiryAlert> findByTenantIdOrderByDueOnAsc(UUID tenantId);
}
