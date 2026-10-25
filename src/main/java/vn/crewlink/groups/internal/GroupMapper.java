package vn.crewlink.groups.internal;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
interface GroupMapper {
	GroupView toView(EmployeeGroup group);
	JoinRequestView toView(GroupJoinRequest request);
}
