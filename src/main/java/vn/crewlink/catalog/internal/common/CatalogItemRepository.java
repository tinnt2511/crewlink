package vn.crewlink.catalog.internal.common;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface CatalogItemRepository extends JpaRepository<CatalogItem, UUID> {
	boolean existsByTenantIdAndKindAndCode(UUID tenantId, CatalogKind kind, String code);
	Optional<CatalogItem> findByIdAndTenantId(UUID id, UUID tenantId);
	List<CatalogItem> findByTenantIdAndKindOrderByCode(UUID tenantId, CatalogKind kind);
	List<CatalogItem> findByTenantIdOrderByKindAscCodeAsc(UUID tenantId);
}
