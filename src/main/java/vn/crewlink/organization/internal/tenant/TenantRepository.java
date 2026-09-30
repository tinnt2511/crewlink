package vn.crewlink.organization.internal.tenant;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface TenantRepository extends JpaRepository<Tenant, UUID> {

	Optional<Tenant> findByCode(String code);

	boolean existsByCode(String code);
}
