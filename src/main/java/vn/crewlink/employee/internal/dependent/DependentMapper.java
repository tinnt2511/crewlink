package vn.crewlink.employee.internal.dependent;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
interface DependentMapper {
	@Mapping(target = "identityNumber", source = "identityNumber")
	@Mapping(target = "taxCode", source = "taxCode")
	DependentResponse toResponse(EmployeeDependent dependent, String identityNumber, String taxCode);
}
