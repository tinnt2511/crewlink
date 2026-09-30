package vn.crewlink.employee.internal.profile;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
interface EmployeeMapper {
	@Mapping(target = "nationalId", source = "nationalId")
	EmployeeResponse toResponse(Employee employee, String nationalId);
}
