package vn.crewlink.employee.internal.emergency;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface EmergencyContactMapper {
	EmergencyContactResponse toResponse(EmergencyContact contact);
}
