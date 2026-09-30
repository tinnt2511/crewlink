package vn.crewlink.organization.internal.unit;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface OrgUnitRepository extends JpaRepository<OrgUnit, UUID> {

	List<OrgUnit> findByTenantId(UUID tenantId);

	Optional<OrgUnit> findByTenantIdAndCode(UUID tenantId, String code);

	boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
