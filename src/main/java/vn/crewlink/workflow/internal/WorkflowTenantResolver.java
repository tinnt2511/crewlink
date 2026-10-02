package vn.crewlink.workflow.internal;

import java.util.UUID;
import org.springframework.stereotype.Service;
import vn.crewlink.organization.OrganizationQuery;

/** Chuẩn hóa tenant code/UUID ở biên REST, giữ UUID trong nghiệp vụ và database. */
@Service
class WorkflowTenantResolver {
	private final OrganizationQuery organizations;
	WorkflowTenantResolver(OrganizationQuery organizations) { this.organizations = organizations; }
	UUID resolve(String value) {
		try { return UUID.fromString(value); }
		catch (IllegalArgumentException ex) { return organizations.tenantIdOfCode(value); }
	}
}
