package vn.crewlink.iam.internal.auth;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface SsoIdentityMapper {
	SsoLinkResponse toResponse(ExternalIdentity identity);
}
