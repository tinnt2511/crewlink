package vn.crewlink.organization.internal.worksite;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface WorkSiteRepository extends JpaRepository<WorkSite, UUID> {

	List<WorkSite> findByTenantId(UUID tenantId);

	List<WorkSite> findByTenantIdAndStatus(UUID tenantId, String status);
}
