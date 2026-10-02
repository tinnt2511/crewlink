package vn.crewlink.organization.internal.unit;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface OrgUnitVersionMapper {
	OrgUnitVersionResponse toResponse(OrgUnitVersion version);
}
