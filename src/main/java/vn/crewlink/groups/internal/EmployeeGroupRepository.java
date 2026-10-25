package vn.crewlink.groups.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface EmployeeGroupRepository extends JpaRepository<EmployeeGroup, UUID> {
	Optional<EmployeeGroup> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);
	List<EmployeeGroup> findByTenantIdAndDeletedAtIsNullAndNameContainingIgnoreCaseOrderByName(UUID tenantId, String name);
	List<EmployeeGroup> findByTenantIdAndDeletedAtIsNullAndIdInOrderByName(UUID tenantId, Collection<UUID> ids);
	List<EmployeeGroup> findByTenantIdAndDeletedAtIsNullOrderByName(UUID tenantId);
	long countByTenantIdAndParentIdAndDeletedAtIsNull(UUID tenantId, UUID parentId);
}
