package vn.crewlink.organization.internal.tenant;

import java.util.UUID;

record TenantResponse(
		UUID id,
		String code,
		String name, String taxCode, String address, String legalRepresentative) {
}
