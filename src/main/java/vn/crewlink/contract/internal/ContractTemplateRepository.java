package vn.crewlink.contract.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ContractTemplateRepository extends JpaRepository<ContractTemplate, UUID> {
	List<ContractTemplate> findByTenantIdOrderByCodeAscVersionDesc(UUID tenantId);
	Optional<ContractTemplate> findByIdAndTenantId(UUID id, UUID tenantId);
	Optional<ContractTemplate> findFirstByTenantIdAndCodeOrderByVersionDesc(UUID tenantId, String code);
}
