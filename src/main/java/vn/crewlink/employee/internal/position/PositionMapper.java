package vn.crewlink.employee.internal.position;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface PositionMapper {
	PositionResponse position(Position position);
	JobLevelResponse level(JobLevel level);
}
