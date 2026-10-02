package vn.crewlink.contract.internal;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.contract.ContractPermissions;
import vn.crewlink.iam.DataScopeService;
import vn.crewlink.storage.RecordFilePolicy;

@Component
class ContractRecordPolicy implements RecordFilePolicy {
	private final ContractDocumentRepository documents;
	private final DataScopeService scopes;
	ContractRecordPolicy(ContractDocumentRepository documents, DataScopeService scopes) {
		this.documents = documents; this.scopes = scopes;
	}
	@Override public String module() { return "CONTRACT"; }
	@Override public boolean canRead(UUID tenantId, UUID recordId) {
		return documents.findByIdAndTenantId(recordId, tenantId).map(document ->
				scopes.grants(ContractPermissions.CONTRACT_READ).stream().anyMatch(grant ->
					(grant.type().equals("COMPANY") && (grant.scopeId() == null || tenantId.equals(grant.scopeId())))
						|| (grant.type().equals("SELF") && document.getEmployeeId().equals(grant.employeeId())))).orElse(false);
	}
	@Override public boolean canWrite(UUID tenantId, UUID recordId) {
		if (documents.findByIdAndTenantId(recordId, tenantId).isEmpty()) return false;
		return scopes.grants(ContractPermissions.CONTRACT_WRITE).stream().anyMatch(grant ->
				grant.type().equals("COMPANY") && (grant.scopeId() == null || tenantId.equals(grant.scopeId())));
	}
}
