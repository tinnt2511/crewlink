package vn.crewlink.document.internal;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface DocumentGroupRepository extends JpaRepository<DocumentGroup, UUID> {
	List<DocumentGroup> findByTenantIdOrderBySortOrderAscCodeAsc(UUID tenantId);
	Optional<DocumentGroup> findByIdAndTenantId(UUID id, UUID tenantId);
	boolean existsByTenantIdAndCode(UUID tenantId, String code);
}
interface CompanyDocumentRepository extends JpaRepository<CompanyDocument, UUID> {
	Optional<CompanyDocument> findByIdAndTenantId(UUID id, UUID tenantId);
	List<CompanyDocument> findByTenantIdOrderByUpdatedAtDesc(UUID tenantId);
}
interface CompanyDocumentFileRepository extends JpaRepository<CompanyDocumentFile, UUID> {
	List<CompanyDocumentFile> findByDocumentIdOrderByVersionNoDesc(UUID documentId);
	List<CompanyDocumentFile> findByDocumentIdInOrderByVersionNoDesc(Collection<UUID> documentIds);
	Optional<CompanyDocumentFile> findByDocumentIdAndFileId(UUID documentId, UUID fileId);
}
