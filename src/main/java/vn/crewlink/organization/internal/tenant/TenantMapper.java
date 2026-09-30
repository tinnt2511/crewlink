package vn.crewlink.organization.internal.tenant;
import org.mapstruct.Mapper;
@Mapper(componentModel = "spring")
interface TenantMapper { TenantResponse toResponse(Tenant tenant); }
