package vn.crewlink.leave.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface LeaveMapper {
	LeaveView toView(LeaveRequest request);
}
