package vn.crewlink.document.internal;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.document.DocumentPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.storage.RecordFilePolicy;

/** Tài liệu mật chỉ người có DOCUMENT_MANAGE (phạm vi công ty) đọc được; còn lại cần DOCUMENT_READ. */
@Component
class DocumentRecordPolicy implements RecordFilePolicy {
	static final String MODULE = "COMPANY_DOCUMENT";
	private final CompanyDocumentRepository documents;
	private final DataScopeService scopes;
	DocumentRecordPolicy(CompanyDocumentRepository documents, DataScopeService scopes) { this.documents = documents; this.scopes = scopes; }
	@Override public String module() { return MODULE; }
	@Override public boolean canRead(UUID tenantId, UUID recordId) {
		return documents.findByIdAndTenantId(recordId, tenantId).map(d -> hasCompany(d.isConfidential() ? DocumentPermissions.DOCUMENT_MANAGE : DocumentPermissions.DOCUMENT_READ, tenantId)).orElse(false);
	}
	@Override public boolean canWrite(UUID tenantId, UUID recordId) {
		return documents.findByIdAndTenantId(recordId, tenantId).isPresent() && hasCompany(DocumentPermissions.DOCUMENT_MANAGE, tenantId);
	}
	private boolean hasCompany(String permission, UUID tenantId) {
		return scopes.grants(permission).stream().anyMatch(g -> g.type().equals("COMPANY") && (g.scopeId() == null || tenantId.equals(g.scopeId())));
	}
}
