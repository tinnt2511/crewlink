package vn.crewlink.policy.internal;

import java.util.UUID;
import org.springframework.stereotype.Component;
import vn.crewlink.iam.DataScopeService;

@Component
class PolicyAccess {
	private final DataScopeService scopes;
	PolicyAccess(DataScopeService scopes) { this.scopes = scopes; }
	void requireCompany(String permission, UUID tenantId) { scopes.requireCompany(permission, tenantId); }
}
